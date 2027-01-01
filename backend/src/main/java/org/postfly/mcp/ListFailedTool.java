package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.wholeNumber;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.delivery.Delivery;
import org.postfly.delivery.DeliveryRepository;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationService;
import org.postfly.stats.Stats;
import org.postfly.stats.StatsService;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code list_failed_deliveries}: the deliveries that failed and were not sent again, by
 * destination, as the stats count them and a bulk retry retries them, with the latest of them.
 */
@Component
class ListFailedTool implements McpTool {

    static final String NAME = "list_failed_deliveries";

    static final String DESTINATION_ID = "destinationId";
    static final String LIMIT = "limit";

    static final int DEFAULT_LIMIT = 5;
    static final int MAX_LIMIT = 50;

    static final String NO_SUCH_DESTINATION_MESSAGE = "There is no destination with this id.";

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "List failed deliveries",
                    """
                    The deliveries that failed after their last attempt and were not sent again, \
                    by destination: how many, when the first and the last of them failed, and the \
                    latest of them with the HTTP status or error of their last attempt. These are \
                    the deliveries that a bulk retry of the destination sends again. Call \
                    explain_failure with the id of one for what its attempts came to.\
                    """,
                    ApiKeyScope.READ,
                    Hints.READ_ONLY,
                    object(
                            fields(
                                    DESTINATION_ID,
                                    id("The id of a destination, for its failed deliveries only."),
                                    LIMIT,
                                    wholeNumber(
                                            "How many of the latest failed deliveries to show for"
                                                    + " each destination.",
                                            1,
                                            MAX_LIMIT,
                                            DEFAULT_LIMIT))));

    private final StatsService stats;
    private final DeliveryRepository deliveries;
    private final DestinationService destinations;

    ListFailedTool(
            StatsService stats, DeliveryRepository deliveries, DestinationService destinations) {
        this.stats = stats;
        this.deliveries = deliveries;
        this.destinations = destinations;
    }

    /**
     * @param failedAt when its last attempt failed
     * @param lastStatus the HTTP status of its last attempt, or {@code null}
     * @param lastError what went wrong in its last attempt, in Postfly's words, or {@code null}
     */
    record FailedRow(
            UUID id,
            UUID eventId,
            int attemptCount,
            @Nullable Integer lastStatus,
            @Nullable String lastError,
            Instant failedAt) {}

    /**
     * @param destinationName the name of the destination, or {@code null} if it is gone
     * @param latest the latest of them, the one that failed last first
     */
    record AtDestination(
            UUID destinationId,
            @Nullable String destinationName,
            long count,
            Instant firstFailedAt,
            Instant lastFailedAt,
            List<FailedRow> latest) {}

    /**
     * @param total how many failed and were not sent again, at the destinations of the list
     * @param byDestination the destination with the most first
     */
    record Failed(long total, List<AtDestination> byDestination) {}

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        Arguments arguments = Arguments.of(given, SPEC.inputSchema());
        UUID only = arguments.id(DESTINATION_ID);
        int limit = arguments.wholeNumber(LIMIT, 1, MAX_LIMIT, DEFAULT_LIMIT);
        if (only != null && destinations.find(only).isEmpty()) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND, ApiError.NOT_FOUND, NO_SUCH_DESTINATION_MESSAGE);
        }
        Map<UUID, String> names =
                destinations.list().stream()
                        .collect(Collectors.toMap(Destination::getId, Destination::getName));
        List<AtDestination> byDestination =
                stats.now().failed().byDestination().stream()
                        .filter(at -> only == null || at.destinationId().equals(only))
                        .map(at -> atDestination(at, names.get(at.destinationId()), limit))
                        .toList();
        Failed failed =
                new Failed(
                        byDestination.stream().mapToLong(AtDestination::count).sum(),
                        byDestination);
        String summary =
                failed.total() == 0
                        ? "No delivery failed that was not sent again."
                        : "%s failed and %s not sent again, at %s."
                                .formatted(
                                        OverviewTool.count(failed.total(), "delivery"),
                                        failed.total() == 1 ? "was" : "were",
                                        OverviewTool.count(byDestination.size(), "destination"));
        return new Answer(summary, failed);
    }

    private AtDestination atDestination(Stats.AtDestination at, @Nullable String name, int limit) {
        return new AtDestination(
                at.destinationId(),
                name,
                at.count(),
                at.firstFailedAt(),
                at.lastFailedAt(),
                deliveries.findLatestFailed(at.destinationId(), Limit.of(limit)).stream()
                        .map(ListFailedTool::rowOf)
                        .toList());
    }

    private static FailedRow rowOf(Delivery delivery) {
        return new FailedRow(
                delivery.getId(),
                // The id is there without loading the event.
                delivery.getEvent().getId(),
                delivery.getAttemptCount(),
                delivery.getLastStatus(),
                delivery.getLastError(),
                delivery.getUpdatedAt());
    }
}
