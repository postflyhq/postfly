package org.postfly.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.common.RedactedHeaders.HeaderView;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationService;
import org.postfly.destinations.TimeoutLimit;
import org.postfly.events.EventDeliveries.AttemptView;
import org.postfly.events.EventDeliveries.DeliveryView;
import org.springframework.stereotype.Service;

/**
 * Finds why a delivery fails: the category of its latest attempt, and whether the failure is about
 * the delivery or about its destination, by what the other deliveries to the destination came to.
 *
 * <ul>
 *   <li>A delivery to the destination succeeded between the first attempt of this one that failed
 *       and its latest: the failure is about this delivery ({@code event}), since the destination
 *       takes others.
 *   <li>Otherwise, when other deliveries to the destination failed since its last success before
 *       this one, everything to it fails ({@code destination}), since the first of those attempts.
 *   <li>Otherwise nothing else tells, and the category does: a destination that refused the payload
 *       or acknowledged the delivery as failed took the request, and the failure is about this
 *       delivery. Every other failure is one of the destination.
 * </ul>
 *
 * <p>It asks the database one question after the other, with no transaction around them, so that it
 * holds one database connection at a time. The successes come from the partial index of the
 * deliveries that succeeded. The failures cost by the deliveries to the destination that fail.
 */
@Service
public class DiagnosisService {

    /** Successes are counted up to this many. */
    static final int MOST_COUNTED = 1000;

    /** A moment after every moment that a delivery can have, to ask for the latest success by. */
    private static final Instant NO_END = Instant.parse("9999-12-31T00:00:00Z");

    private static final String RETRY_AFTER = "Retry-After";

    private final DeliveryRepository deliveries;
    private final DeliveryHistory history;
    private final DestinationService destinations;
    private final TimeoutLimit timeoutLimit;

    DiagnosisService(
            DeliveryRepository deliveries,
            DeliveryHistory history,
            DestinationService destinations,
            TimeoutLimit timeoutLimit) {
        this.deliveries = deliveries;
        this.history = history;
        this.destinations = destinations;
        this.timeoutLimit = timeoutLimit;
    }

    /** A delivery with its attempts, as the API shows it, or empty if there is none with the id. */
    public Optional<DeliveryView> find(UUID deliveryId) {
        return history.find(deliveryId);
    }

    /**
     * The diagnosis of a delivery.
     *
     * @return the diagnosis, or empty if the latest attempt of the delivery did not fail, or it has
     *     none
     */
    public Optional<Diagnosis> of(DeliveryView delivery) {
        List<AttemptView> attempts = delivery.attempts();
        if (attempts.isEmpty()) {
            return Optional.empty();
        }
        AttemptView last = attempts.getLast();
        Optional<FailureCategory> found = categoryOf(last);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        FailureCategory category = found.get();
        List<AttemptView> failed =
                attempts.stream().filter(attempt -> categoryOf(attempt).isPresent()).toList();
        long alike =
                failed.stream().filter(attempt -> categoryOf(attempt).get() == category).count();
        Instant firstAt = failed.getFirst().attemptedAt();
        Instant lastAt = last.attemptedAt();

        UUID destinationId = delivery.destinationId();
        Destination destination = destinations.find(destinationId).orElse(null);
        // A name is written as it was given, also at the start of a sentence.
        String name = destination == null ? "the destination" : destination.getName();
        String first = destination == null ? "The destination" : destination.getName();

        Optional<Instant> lastSucceeded = deliveries.lastSucceededAt(destinationId, NO_END);
        Optional<Instant> succeededBefore =
                lastSucceeded.isPresent() && !lastSucceeded.get().isAfter(firstAt)
                        ? lastSucceeded
                        : deliveries.lastSucceededAt(destinationId, firstAt);
        long succeededMeanwhile =
                lastAt.isAfter(firstAt)
                        ? deliveries.countSucceeded(destinationId, firstAt, lastAt, MOST_COUNTED)
                        : 0;
        Others others =
                Others.of(
                        deliveries.failingAfter(
                                destinationId,
                                delivery.id(),
                                succeededBefore.orElse(Instant.EPOCH)),
                        category);

        boolean ofTheEvent;
        Instant since = firstAt;
        if (succeededMeanwhile > 0) {
            ofTheEvent = true;
        } else if (others.count() > 0) {
            ofTheEvent = false;
            if (others.firstFailedAt().isBefore(since)) {
                since = others.firstFailedAt();
            }
        } else {
            ofTheEvent = category.isOfTheEvent();
        }

        List<String> evidence = new ArrayList<>();
        if (succeededMeanwhile > 0) {
            evidence.add(
                    "%s to %s succeeded while this one failed."
                            .formatted(deliveries(succeededMeanwhile), name));
        } else if (lastSucceeded.isEmpty()) {
            evidence.add("Postfly keeps no delivery to %s that succeeded.".formatted(name));
        } else if (!lastSucceeded.get().isAfter(firstAt)) {
            evidence.add(
                    "No delivery to %s succeeded since this one first failed.".formatted(name));
        } else if (lastAt.isAfter(firstAt)) {
            evidence.add("No delivery to %s succeeded while this one failed.".formatted(name));
        }
        if (lastSucceeded.isPresent() && lastSucceeded.get().isAfter(lastAt)) {
            evidence.add(
                    "A delivery to %s succeeded after the latest attempt of this one%s."
                            .formatted(
                                    name,
                                    ofTheEvent
                                            ? ""
                                            : ", so the destination takes deliveries again"));
        }
        evidence.add(others.said(name, succeededBefore.isPresent()));
        evidence.addAll(aboutTheCategory(category, last, destination, name, first));

        return Optional.of(
                new Diagnosis(
                        delivery.id(),
                        destinationId,
                        attempts.size(),
                        category.value(),
                        summaryOf(category, name, first, last.statusCode(), alike, attempts.size()),
                        ofTheEvent ? Diagnosis.OF_THE_EVENT : Diagnosis.OF_THE_DESTINATION,
                        since,
                        lastSucceeded.orElse(null),
                        evidence,
                        category.suggestions()));
    }

    static Optional<FailureCategory> categoryOf(AttemptView attempt) {
        return FailureCategory.of(attempt.statusCode(), attempt.error(), attempt.ackStatus());
    }

    /**
     * The other deliveries to the destination that fail.
     *
     * @param count how many
     * @param alike how many of them fail in the category of this one
     * @param firstFailedAt when the first of them failed, or {@code null} if there are none
     */
    private record Others(long count, long alike, @Nullable Instant firstFailedAt) {

        static Others of(List<FailingGroup> groups, FailureCategory category) {
            long count = 0;
            long alike = 0;
            Instant first = null;
            for (FailingGroup group : groups) {
                count += group.count();
                if (FailureCategory.of(group.lastStatus(), group.lastError(), null)
                        .filter(found -> found == category)
                        .isPresent()) {
                    alike += group.count();
                }
                if (first == null || group.firstFailedAt().isBefore(first)) {
                    first = group.firstFailedAt();
                }
            }
            return new Others(count, alike, first);
        }

        String said(String name, boolean hadSucceeded) {
            String since = hadSucceeded ? " since the last success before this one" : "";
            if (count == 0) {
                return "No other delivery to %s failed%s.".formatted(name, since);
            }
            if (count == 1) {
                return "Another delivery to %s failed%s, %s."
                        .formatted(name, since, alike == 1 ? "the same way" : "in another way");
            }
            String how;
            if (alike == count) {
                how = "all of them the same way";
            } else if (alike == 0) {
                how = "none of them the same way";
            } else {
                how = alike + " of them the same way";
            }
            return "%d other deliveries to %s failed%s, %s.".formatted(count, name, since, how);
        }
    }

    /**
     * What happened, with how many of the attempts it happened to.
     *
     * @param name what the destination is called
     * @param first what it is called at the start of a sentence
     */
    static String summaryOf(
            FailureCategory category,
            String name,
            String first,
            @Nullable Integer status,
            long alike,
            int attempts) {
        String what =
                switch (category) {
                    case DNS_FAILURE -> "The host name of %s could not be resolved".formatted(name);
                    case CONNECTION_REFUSED -> "%s refused the connection".formatted(first);
                    case TLS_ERROR ->
                            "The secure connection (TLS) to %s could not be set up".formatted(name);
                    case TIMEOUT ->
                            status == null
                                    ? "%s did not answer in time".formatted(first)
                                    : "%s answered %d Request Timeout".formatted(first, status);
                    case SSRF_BLOCKED ->
                            "Postfly may not send to the address of %s".formatted(name);
                    case AUTH_REJECTED ->
                            "%s refused the delivery with %d".formatted(first, status);
                    case NOT_FOUND -> "%s answered 404 Not Found".formatted(first);
                    case PAYLOAD_REJECTED ->
                            "%s refused the payload with %d".formatted(first, status);
                    case RATE_LIMITED -> "%s asked Postfly to slow down with 429".formatted(first);
                    case SERVER_ERROR -> "%s failed with %d".formatted(first, status);
                    case ACK_FAILED -> "%s acknowledged the delivery as failed".formatted(first);
                    case ACK_TIMEOUT ->
                            "%s did not acknowledge the delivery in time".formatted(first);
                    case UNKNOWN ->
                            status == null
                                    ? "The delivery to %s failed".formatted(name)
                                    : "The delivery to %s failed with %d".formatted(name, status);
                };
        String how;
        if (attempts == 1) {
            how = "in its only attempt";
        } else if (alike == 2 && attempts == 2) {
            how = "in both attempts";
        } else if (alike == attempts) {
            how = "in all %d attempts".formatted(attempts);
        } else {
            how = "in %d of %d attempts, the latest too".formatted(alike, attempts);
        }
        return what + " " + how + ".";
    }

    /** What the destination has that fits the category, such as the headers that it sends. */
    private List<String> aboutTheCategory(
            FailureCategory category,
            AttemptView last,
            @Nullable Destination destination,
            String name,
            String first) {
        List<String> said = new ArrayList<>();
        switch (category) {
            case RATE_LIMITED ->
                    retryAfter(last)
                            .ifPresent(wait ->
                                    said.add(
                                            "%s asked to wait %d seconds before the next request."
                                                    .formatted(first, wait.toSeconds())));
            case TIMEOUT -> {
                if (destination != null && last.statusCode() == null) {
                    int timeout = destination.getTimeoutMs();
                    said.add(
                            "The timeout of %s is %d ms%s."
                                    .formatted(
                                            name,
                                            timeout,
                                            timeout < timeoutLimit.maxMs()
                                                    ? ", and it can be raised up to %d ms"
                                                            .formatted(timeoutLimit.maxMs())
                                                    : ", the longest that Postfly allows"));
                }
            }
            case AUTH_REJECTED -> {
                if (destination != null) {
                    List<String> headers = destinations.headerNames(destination);
                    if (headers != null) {
                        said.add(
                                headers.isEmpty()
                                        ? "%s has no headers of its own, such as Authorization."
                                                .formatted(first)
                                        : "%s sends headers of its own: %s."
                                                .formatted(first, String.join(", ", headers)));
                    }
                    said.add(
                            destination.getSigningSecret() == null
                                    ? "%s has no signing secret, so its deliveries are not signed."
                                            .formatted(first)
                                    : "%s signs its deliveries with its signing secret."
                                            .formatted(first));
                }
            }
            default -> {}
        }
        return said;
    }

    /** The wait that the latest answer asked for, as a number of seconds or a date. */
    private static Optional<Duration> retryAfter(AttemptView attempt) {
        if (attempt.responseHeaders() == null) {
            return Optional.empty();
        }
        return attempt.responseHeaders().stream()
                .filter(header -> header.name().equalsIgnoreCase(RETRY_AFTER))
                .map(HeaderView::value)
                .filter(value -> value != null)
                .findFirst()
                .flatMap(value -> RetryAfter.parse(value, attempt.attemptedAt()));
    }

    private static String deliveries(long count) {
        if (count >= MOST_COUNTED) {
            return MOST_COUNTED + " or more deliveries";
        }
        return count == 1 ? "1 delivery" : count + " deliveries";
    }
}
