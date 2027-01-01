package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.CountAtBucket;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestData;
import org.postfly.common.JsonFields;
import org.postfly.connections.Connection;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationRepository;
import org.postfly.destinations.TimeoutLimit;
import org.postfly.events.Event;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The metrics of the deliveries: what entered each state, and the queue. */
@IntegrationTest
class DeliveryMetricsTests {

    /** Matches no event of {@link TestData#event}, whose type is "test". */
    private static final String REFUNDS_ONLY =
            """
            [{"path": "$.type", "op": "eq", "value": "refund"}]
            """;

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private DeliveryMetrics metrics;

    @Autowired private MeterRegistry meters;

    @Autowired private RedeliveryService redelivery;

    @Autowired private DestinationRepository destinations;

    @Autowired private JdbcClient jdbc;

    @Autowired private PlatformTransactionManager transactions;

    private Source source;

    @BeforeEach
    void createASource() {
        data.deleteEverything();
        source = data.source("orders");
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    // What entered each state

    @Test
    void everyStateIsCountedFromTheStart() {
        for (DeliveryState state : DeliveryState.values()) {
            assertThat(
                            meters.find("postfly.deliveries")
                                    .tag("state", state.name().toLowerCase(Locale.ROOT))
                                    .counter())
                    .as(state.name())
                    .isNotNull();
        }
    }

    @Test
    void webhookCountsItsDeliveriesByTheStateThatTheyStartIn() {
        data.connection(source, data.destination());
        data.connection(source, data.destination(), data.json(REFUNDS_ONLY), true);
        Counts before = counts();

        assertThat(
                        mvc.post()
                                .uri("/in/orders")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"type\": \"paid\"}"))
                .hasStatusOk();

        assertThat(counts().minus(before)).isEqualTo(new Counts(1, 1, 0));
    }

    @Test
    void replayCountsItsDeliveriesByTheStateThatTheyStartIn() {
        data.connection(source, data.destination());
        data.connection(source, data.destination(), data.json(REFUNDS_ONLY), true);
        Event event = data.event(source);
        Counts before = counts();

        redelivery.replay(
                event.getId(),
                JsonFields.of(data.json("{}"), RedeliveryService.FIELDS_OF_A_REPLAY));

        assertThat(counts().minus(before)).isEqualTo(new Counts(1, 1, 0));
    }

    @Test
    void retryCountsTheDeliveryThatItStores() {
        UUID failed = failed(data.connection(source, data.destination()));
        Counts before = counts();

        assertThat(redelivery.retry(failed)).isPresent();

        assertThat(counts().minus(before)).isEqualTo(new Counts(1, 0, 0));
    }

    @Test
    void bulkRetryCountsTheDeliveriesThatItStores() {
        Destination destination = data.destination();
        Connection connection = data.connection(source, destination);
        for (int i = 0; i < 3; i++) {
            failed(connection);
        }
        Counts before = counts();

        int retried =
                redelivery.retryFailed(
                        JsonFields.of(
                                data.json(
                                        "{\"destinationId\": \"%s\"}"
                                                .formatted(destination.getId())),
                                RedeliveryService.FIELDS_OF_A_BULK_RETRY));

        assertThat(retried).isEqualTo(3);
        assertThat(counts().minus(before)).isEqualTo(new Counts(3, 0, 0));
    }

    /** What a transaction stores is counted when it commits, and not at all if it rolls back. */
    @Test
    void deliveriesAreCountedWhenTheirTransactionCommits() {
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        double before = entered(DeliveryState.SUCCEEDED);

        transaction.executeWithoutResult(status -> {
            metrics.entered(DeliveryState.SUCCEEDED, 2);
            assertThat(entered(DeliveryState.SUCCEEDED)).as("not yet").isEqualTo(before);
        });
        assertThat(entered(DeliveryState.SUCCEEDED) - before).isEqualTo(2);

        transaction.executeWithoutResult(status -> {
            metrics.entered(DeliveryState.SUCCEEDED, 5);
            status.setRollbackOnly();
        });
        assertThat(entered(DeliveryState.SUCCEEDED) - before).as("rolled back").isEqualTo(2);

        metrics.entered(DeliveryState.SUCCEEDED, 1);
        assertThat(entered(DeliveryState.SUCCEEDED) - before).as("outside").isEqualTo(3);
    }

    /**
     * Nothing is counted for a transaction that fails as it commits, as one does that the database
     * refuses then. A synchronization that throws before the commit stands in for the database.
     */
    @Test
    void deliveriesAreNotCountedWhenTheirCommitFails() {
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        double before = entered(DeliveryState.SUCCEEDED);

        assertThatThrownBy(() ->
                        transaction.executeWithoutResult(status -> {
                            metrics.entered(DeliveryState.SUCCEEDED, 2);
                            TransactionSynchronizationManager.registerSynchronization(
                                    new TransactionSynchronization() {
                                        @Override
                                        public void beforeCommit(boolean readOnly) {
                                            throw new IllegalStateException("refused");
                                        }
                                    });
                        }))
                .hasMessage("refused");

        assertThat(entered(DeliveryState.SUCCEEDED)).isEqualTo(before);
    }

    // The queue

    @Test
    void queueHasTheDeliveriesThatAreDueAndHowLongTheFirstOneWaits() {
        Destination open = data.destination();
        Destination paused = data.destination();
        paused.setPaused(true);
        destinations.saveAndFlush(paused);
        Connection toOpen = data.connection(source, open);
        Connection toPaused = data.connection(source, paused);
        // Due: pending or retrying, with their time come.
        dueSince(delivery(toOpen), "PENDING", "90 seconds");
        dueSince(delivery(toOpen), "PENDING", "30 seconds");
        dueSince(delivery(toOpen), "RETRYING", "10 seconds");
        // Not due: later, to a paused destination, being sent, or done.
        dueSince(delivery(toOpen), "RETRYING", "-1 hour");
        dueSince(delivery(toPaused), "PENDING", "2 hours");
        dueSince(delivery(toOpen), "IN_FLIGHT", "3 hours");
        dueSince(delivery(toOpen), "FAILED", "4 hours");

        assertThat(gauge("postfly.queue.due")).isEqualTo(3);
        assertThat(gauge("postfly.queue.oldest.due")).isCloseTo(90, within(5.0));
    }

    @Test
    void queueWithNothingDueIsEmpty() {
        dueSince(delivery(data.connection(source, data.destination())), "RETRYING", "-1 minute");

        assertThat(gauge("postfly.queue.due")).isZero();
        assertThat(gauge("postfly.queue.oldest.due")).isZero();
    }

    @Test
    void deliveriesThatAwaitTheirAckAreCountedAndAreNotDue() {
        Connection connection = data.connection(source, data.destination());
        dueSince(delivery(connection), "AWAITING_ACK", "1 hour");
        dueSince(delivery(connection), "AWAITING_ACK", "2 hours");
        dueSince(delivery(connection), "IN_FLIGHT", "3 hours");

        assertThat(gauge("postfly.deliveries.awaiting.ack")).isEqualTo(2);
        assertThat(gauge("postfly.queue.due")).isZero();
    }

    @Test
    void queueThatCannotBeReadIsNotANumber() {
        DeliveryRepository broken = mock(DeliveryRepository.class);
        when(broken.countAwaitingAck()).thenThrow(new DataAccessResourceFailureException("gone"));
        when(broken.countDue()).thenThrow(new DataAccessResourceFailureException("gone"));
        when(broken.secondsDueTheLongest())
                .thenThrow(new DataAccessResourceFailureException("gone"));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new DeliveryMetrics(registry, broken, new TimeoutLimit(TimeoutLimit.DEFAULT_MS));

        assertThat(registry.get("postfly.deliveries.awaiting.ack").gauge().value()).isNaN();
        assertThat(registry.get("postfly.queue.due").gauge().value()).isNaN();
        assertThat(registry.get("postfly.queue.oldest.due").gauge().value()).isNaN();
    }

    // How long the attempts take

    @Test
    void durationHasBucketsUpToTheLongestTimeoutOfADestination() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DeliveryMetrics own =
                new DeliveryMetrics(
                        registry,
                        mock(DeliveryRepository.class),
                        new TimeoutLimit(TimeoutLimit.DEFAULT_MS));

        own.attemptTook(new AttemptResult.Response(204, List.of(), "", 3));
        own.attemptTook(new AttemptResult.Response(204, List.of(), "", 45_000));
        own.attemptTook(new AttemptResult.Failure("cut off", true, 600_250));
        own.attemptTook(new AttemptResult.Failure("not sent", false, null));

        Timer duration = registry.get("postfly.delivery.duration").timer();
        CountAtBucket[] buckets = duration.takeSnapshot().histogramCounts();
        assertThat(
                        Arrays.stream(buckets)
                                .mapToDouble(b -> b.bucket(TimeUnit.MILLISECONDS))
                                .toArray())
                .containsExactly(
                        5, 10, 25, 50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000, 30_000, 60_000,
                        120_000, 300_000, 600_000);
        assertThat(buckets[buckets.length - 1].bucket(TimeUnit.MILLISECONDS))
                .as("the longest timeout that a destination can have")
                .isEqualTo(TimeoutLimit.DEFAULT_MS);
        assertThat(duration.count()).as("the attempt that was not sent is not in it").isEqualTo(3);
        assertThat(buckets[0].count()).as("up to 5 ms").isEqualTo(1);
        assertThat(buckets[11].count()).as("up to 30 s").isEqualTo(1);
        assertThat(buckets[12].count()).as("up to 60 s").isEqualTo(2);
        assertThat(buckets[buckets.length - 1].count())
                .as("up to 10 minutes, without the attempt that ran into the timeout")
                .isEqualTo(2);
    }

    @Test
    void lastBucketIsTheLongestTimeoutThatTheSettingAllows() {
        assertThat(DeliveryMetrics.buckets(new TimeoutLimit(45_000)))
                .extracting(Duration::toMillis)
                .containsExactly(
                        5L, 10L, 25L, 50L, 100L, 250L, 500L, 1_000L, 2_500L, 5_000L, 10_000L,
                        30_000L, 45_000L);
        assertThat(DeliveryMetrics.buckets(new TimeoutLimit(3_600_000)))
                .extracting(Duration::toMillis)
                .endsWith(300_000L, 600_000L, 1_800_000L, 3_600_000L);
        assertThat(DeliveryMetrics.buckets(new TimeoutLimit(600_000)))
                .extracting(Duration::toMillis)
                .endsWith(300_000L, 600_000L)
                .doesNotHaveDuplicates();
    }

    // Helpers

    private UUID delivery(Connection connection) {
        return data.delivery(data.event(source), connection).getId();
    }

    private UUID failed(Connection connection) {
        UUID id = delivery(connection);
        jdbc.sql("UPDATE deliveries SET state = 'FAILED', next_attempt_at = NULL WHERE id = ?")
                .param(id)
                .update();
        return id;
    }

    /**
     * Puts the delivery in the state, due since a while before now by the database's clock, or
     * after it if the while is negative.
     */
    private void dueSince(UUID id, String state, String since) {
        jdbc.sql(
                        "UPDATE deliveries SET state = ?,"
                                + " next_attempt_at = now() - CAST(? AS interval) WHERE id = ?")
                .params(state, since, id)
                .update();
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }

    private double entered(DeliveryState state) {
        return meters.get("postfly.deliveries")
                .tag("state", state.name().toLowerCase(Locale.ROOT))
                .counter()
                .count();
    }

    private Counts counts() {
        return new Counts(
                entered(DeliveryState.PENDING),
                entered(DeliveryState.FILTERED),
                entered(DeliveryState.IN_FLIGHT));
    }

    private record Counts(double pending, double filtered, double inFlight) {

        Counts minus(Counts other) {
            return new Counts(
                    pending - other.pending, filtered - other.filtered, inFlight - other.inFlight);
        }
    }
}
