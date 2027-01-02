package org.postfly.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.common.RedactedHeaders.HeaderView;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationService;
import org.postfly.destinations.TimeoutLimit;
import org.postfly.events.EventDeliveries.AttemptView;
import org.postfly.events.EventDeliveries.DeliveryView;
import org.springframework.http.HttpStatus;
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

    /**
     * How long up to the latest attempt of a delivery its destination is looked at by {@link
     * #recent}.
     */
    public static final Duration RECENT = Duration.ofHours(24);

    static final String NO_ATTEMPT_MESSAGE =
            "This delivery has no attempt yet, so there is nothing to diagnose.";

    static final String NOT_FAILED_MESSAGE =
            "The latest attempt of this delivery did not fail, so there is nothing to diagnose.";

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

    /** A delivery whose latest attempt failed, with its diagnosis. */
    public record Diagnosed(DeliveryView delivery, Diagnosis diagnosis) {}

    /**
     * The diagnosis of a delivery, as the API answers it.
     *
     * @throws ApiException {@code 404} if there is no delivery with the id, and {@code 409} with
     *     {@code delivery_not_failed} if it has no attempt or its latest attempt did not fail
     */
    public Diagnosed diagnose(UUID deliveryId) {
        DeliveryView delivery =
                find(deliveryId)
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.NOT_FOUND,
                                        ApiError.NOT_FOUND,
                                        RedeliveryController.NO_SUCH_DELIVERY_MESSAGE));
        Diagnosis diagnosis =
                of(delivery)
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.CONFLICT,
                                        RedeliveryService.NOT_FAILED,
                                        delivery.attempts().isEmpty()
                                                ? NO_ATTEMPT_MESSAGE
                                                : NOT_FAILED_MESSAGE));
        return new Diagnosed(delivery, diagnosis);
    }

    /**
     * The deliveries to a destination in the {@link #RECENT} hours up to a moment.
     *
     * @param hours how many hours they were counted over
     * @param succeeded how many of them succeeded, up to {@value #MOST_COUNTED}
     * @param othersFailing how many others than the one that is asked about failed or wait for a
     *     retry after an attempt in that time
     */
    public record Recent(long hours, long succeeded, long othersFailing) {}

    /**
     * Counts the deliveries to a destination of the {@link #RECENT} hours up to a moment, through
     * the partial indexes of those that succeeded and of those that failed.
     *
     * @param except the delivery that is asked about, which is not counted
     */
    public Recent recent(UUID destinationId, UUID except, Instant upTo) {
        Instant from = upTo.minus(RECENT);
        return new Recent(
                RECENT.toHours(),
                deliveries.countSucceeded(destinationId, from, upTo, MOST_COUNTED),
                deliveries.failingAfter(destinationId, except, from).stream()
                        .mapToLong(FailingGroup::count)
                        .sum());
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

    /**
     * The deliveries that failed and were not sent again, grouped by destination, category and
     * scope. The scope of a group goes by the rules of a delivery, for its deliveries together:
     * {@code event} if a delivery to the destination succeeded between the first attempt of the
     * first of them and the failure of the last, otherwise {@code destination} if other deliveries
     * to the destination failed too, in the group or in another, otherwise the category decides.
     *
     * <p>It reads every failed delivery that nothing repeats, as {@code /api/stats} counts them,
     * and asks the partial index of the successes once for each group.
     */
    public FailedDeliveries failed() {
        Map<UUID, Map<FailureCategory, Group>> byDestination = new LinkedHashMap<>();
        for (FailedGroupCount row : deliveries.countFailedByDestinationAndOutcome()) {
            // A failed delivery whose latest attempt the destination took is one whose
            // acknowledgement failed, and its words say so. Anything else is not known.
            FailureCategory category =
                    FailureCategory.of(row.lastStatus(), row.lastError(), null)
                            .orElse(FailureCategory.UNKNOWN);
            byDestination
                    .computeIfAbsent(
                            row.destinationId(), id -> new EnumMap<>(FailureCategory.class))
                    .merge(category, Group.of(row), Group::and);
        }
        List<FailedDeliveries.FailedAtDestination> destinations = new ArrayList<>();
        long total = 0;
        for (Map.Entry<UUID, Map<FailureCategory, Group>> destination : byDestination.entrySet()) {
            UUID destinationId = destination.getKey();
            Map<FailureCategory, Group> groups = destination.getValue();
            List<FailedDeliveries.FailureGroup> said = new ArrayList<>();
            long count = 0;
            for (Map.Entry<FailureCategory, Group> group : groups.entrySet()) {
                FailureCategory category = group.getKey();
                Group failed = group.getValue();
                boolean ofTheEvent;
                if (deliveries.countSucceeded(
                                destinationId, failed.firstTriedAt(), failed.lastFailedAt(), 1)
                        > 0) {
                    ofTheEvent = true;
                } else if (failed.count() > 1 || groups.size() > 1) {
                    ofTheEvent = false;
                } else {
                    ofTheEvent = category.isOfTheEvent();
                }
                said.add(
                        new FailedDeliveries.FailureGroup(
                                category.value(),
                                ofTheEvent ? Diagnosis.OF_THE_EVENT : Diagnosis.OF_THE_DESTINATION,
                                failed.count(),
                                failed.firstFailedAt(),
                                failed.lastFailedAt()));
                count += failed.count();
            }
            // The largest group first, and of two as large the category that comes first.
            said.sort(
                    Comparator.comparingLong(FailedDeliveries.FailureGroup::count)
                            .reversed()
                            .thenComparing(group -> categoryNamed(group.category()).ordinal()));
            destinations.add(new FailedDeliveries.FailedAtDestination(destinationId, count, said));
            total += count;
        }
        // In the order of the stats: the destination with the most first, then by its id, as
        // PostgreSQL orders ids: byte by byte, as their texts are, not as UUID compares them.
        destinations.sort(
                Comparator.comparingLong(FailedDeliveries.FailedAtDestination::count)
                        .reversed()
                        .thenComparing(destination -> destination.destinationId().toString()));
        return new FailedDeliveries(total, destinations);
    }

    /** Failed deliveries of one category at one destination, as they are added up. */
    private record Group(
            long count, Instant firstTriedAt, Instant firstFailedAt, Instant lastFailedAt) {

        static Group of(FailedGroupCount row) {
            return new Group(
                    row.count(), row.firstTriedAt(), row.firstFailedAt(), row.lastFailedAt());
        }

        Group and(Group other) {
            return new Group(
                    count + other.count,
                    earlier(firstTriedAt, other.firstTriedAt),
                    earlier(firstFailedAt, other.firstFailedAt),
                    lastFailedAt.isAfter(other.lastFailedAt) ? lastFailedAt : other.lastFailedAt);
        }

        private static Instant earlier(Instant one, Instant other) {
            return one.isBefore(other) ? one : other;
        }
    }

    private static FailureCategory categoryNamed(String value) {
        for (FailureCategory category : FailureCategory.values()) {
            if (category.value().equals(value)) {
                return category;
            }
        }
        throw new IllegalArgumentException("No category is named " + value);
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
