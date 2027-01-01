package org.postfly.delivery;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.postfly.destinations.TimeoutLimit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The metrics of the deliveries:
 *
 * <ul>
 *   <li>{@code postfly.deliveries}, a counter by {@code state}: how many deliveries entered each
 *       state at this instance. It is there for every state from the start, at 0.
 *   <li>{@code postfly.delivery.duration}, a histogram: how long the attempts took that reached out
 *       to their destination, until the answer or the error.
 *   <li>{@code postfly.delivery.deferrals}, a counter by {@code reason}: how often a limit of a
 *       destination held back deliveries that were due, at this instance: its limit of deliveries
 *       in flight ({@code concurrency}) or its rate limit ({@code rate}). The worker counts each
 *       limit at each destination once a poll interval at most. It is there for both from the
 *       start, at 0.
 *   <li>{@code postfly.queue.due} and {@code postfly.queue.oldest.due}, in seconds: how many
 *       deliveries are due, and for how long the one that has waited the longest has been due. They
 *       are asked of the database when they are read and never kept, so every instance shows the
 *       whole queue. One that cannot be read is NaN.
 *   <li>{@code postfly.deliveries.awaiting.ack}: how many deliveries their destination took with
 *       202 and acknowledges later, asked of the database in the same way.
 *   <li>{@code postfly.acks}, a counter by {@code result}: what came of the acknowledgements that
 *       destinations were to send, at this instance: {@code succeeded} and {@code failed}, as they
 *       said, and {@code expired}, when the time for one ran out. An acknowledgement that is sent
 *       again is not counted again, and neither is one that Postfly refused.
 * </ul>
 */
@Component
public class DeliveryMetrics {

    /**
     * The upper bounds of the buckets of the histogram, up to the longest timeout that a
     * destination can have, which is the last one: only an attempt that ran into that timeout takes
     * longer.
     */
    static List<Duration> buckets(TimeoutLimit timeoutLimit) {
        return Stream.concat(
                        Stream.of(
                                        5, 10, 25, 50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000,
                                        30_000, 60_000, 120_000, 300_000, 600_000, 1_800_000)
                                .filter(ms -> ms < timeoutLimit.maxMs()),
                        Stream.of(timeoutLimit.maxMs()))
                .map(Duration::ofMillis)
                .toList();
    }

    /** The limits of a destination that can hold back its deliveries, by their names. */
    static final List<String> LIMITS = List.of("concurrency", "rate");

    private final Map<DeliveryState, Counter> entered = new EnumMap<>(DeliveryState.class);
    private final Map<String, Counter> deferrals = new HashMap<>();
    private final Map<AckStatus, Counter> acks = new EnumMap<>(AckStatus.class);
    private final Timer duration;

    DeliveryMetrics(
            MeterRegistry meters, DeliveryRepository deliveries, TimeoutLimit timeoutLimit) {
        for (DeliveryState state : DeliveryState.values()) {
            entered.put(
                    state,
                    Counter.builder("postfly.deliveries")
                            .description("Deliveries that entered a state at this instance")
                            .tag("state", state.name().toLowerCase(Locale.ROOT))
                            .register(meters));
        }
        for (String limit : LIMITS) {
            deferrals.put(
                    limit,
                    Counter.builder("postfly.delivery.deferrals")
                            .description(
                                    "How often a limit of a destination held back deliveries that"
                                            + " were due, at this instance")
                            .tag("reason", limit)
                            .register(meters));
        }
        for (AckStatus status : AckStatus.values()) {
            acks.put(
                    status,
                    Counter.builder("postfly.acks")
                            .description(
                                    "What came of the acknowledgements that destinations were to"
                                            + " send, at this instance")
                            .tag("result", status.value())
                            .register(meters));
        }
        duration =
                Timer.builder("postfly.delivery.duration")
                        .description(
                                "How long the attempts that reached out to their destination took,"
                                        + " until the answer or the error")
                        .serviceLevelObjectives(buckets(timeoutLimit).toArray(Duration[]::new))
                        .register(meters);
        // A gauge whose read fails is NaN: Micrometer catches the failure, and logs it once.
        Gauge.builder("postfly.deliveries.awaiting.ack", deliveries::countAwaitingAck)
                .description("Deliveries that their destination took and acknowledges later")
                .register(meters);
        Gauge.builder("postfly.queue.due", deliveries::countDue)
                .description("Deliveries that are due: waiting, with their time come")
                .register(meters);
        Gauge.builder("postfly.queue.oldest.due", deliveries::secondsDueTheLongest)
                .description("For how long the delivery that has waited the longest has been due")
                .baseUnit("seconds")
                .register(meters);
    }

    /**
     * Counts deliveries that entered a state: when the transaction that stores them commits, or at
     * once outside a transaction. Nothing is counted for one that rolls back.
     */
    public void entered(DeliveryState state, int count) {
        if (count <= 0) {
            return;
        }
        afterCommit(entered.get(state), count);
    }

    /**
     * Counts what came of an acknowledgement that a destination was to send: that it came, as done
     * or as failed, or that its time ran out. When the transaction that notes it commits, as {@link
     * #entered}.
     */
    void acked(AckStatus status) {
        afterCommit(acks.get(status), 1);
    }

    private static void afterCommit(Counter counter, int count) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            counter.increment(count);
                        }
                    });
        } else {
            counter.increment(count);
        }
    }

    /**
     * Counts that a limit held back deliveries that were due at a destination.
     *
     * @param limit one of {@link #LIMITS}
     */
    void heldBack(String limit) {
        Counter counter = deferrals.get(limit);
        if (counter != null) {
            counter.increment();
        }
    }

    /** Notes how long an attempt took, if it reached out to its destination. */
    void attemptTook(AttemptResult result) {
        Integer millis =
                switch (result) {
                    case AttemptResult.Response response -> response.durationMs();
                    case AttemptResult.Failure failure -> failure.durationMs();
                };
        if (millis != null) {
            duration.record(Duration.ofMillis(millis));
        }
    }
}
