package org.postfly.mcp;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.JsonFields;
import org.postfly.connections.Connection;
import org.postfly.connections.ConnectionService;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationService;
import org.postfly.instance.PublicUrl;
import org.postfly.sources.Source;
import org.postfly.sources.SourceService;
import org.postfly.stats.Stats;
import org.postfly.stats.StatsService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** {@code get_overview}: what there is, and how the deliveries are doing right now. */
@Component
class OverviewTool implements McpTool {

    static final String NAME = "get_overview";

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Overview",
                    """
                    A good first call. Lists every source (with the URL that takes its webhooks), \
                    every destination (paused or not) and every connection (from which source to \
                    which destination, enabled or not), with their ids, which the other tools \
                    take. Says how many deliveries wait, are being sent and wait for a retry, and \
                    how many failed and were not sent again, by destination.\
                    """,
                    ApiKeyScope.READ,
                    Hints.READ_ONLY,
                    ToolSchemas.none());

    private final SourceService sources;
    private final DestinationService destinations;
    private final ConnectionService connections;
    private final StatsService stats;
    private final PublicUrl publicUrl;

    OverviewTool(
            SourceService sources,
            DestinationService destinations,
            ConnectionService connections,
            StatsService stats,
            PublicUrl publicUrl) {
        this.sources = sources;
        this.destinations = destinations;
        this.connections = connections;
        this.stats = stats;
        this.publicUrl = publicUrl;
    }

    /**
     * @param ingestUrl where the webhooks of the source are sent
     */
    record SourceRow(
            UUID id,
            String name,
            String slug,
            String ingestUrl,
            String verifier,
            boolean enabled) {}

    record DestinationRow(UUID id, String name, String url, boolean paused) {}

    record ConnectionRow(
            UUID id, @Nullable String name, UUID sourceId, UUID destinationId, boolean enabled) {}

    /**
     * @param destinationName the name of the destination, or {@code null} if it is gone since it
     *     was counted
     */
    record FailedAt(
            UUID destinationId,
            @Nullable String destinationName,
            long count,
            Instant firstFailedAt,
            Instant lastFailedAt) {}

    record Failed(long total, List<FailedAt> byDestination) {}

    record Overview(
            List<SourceRow> sources,
            List<DestinationRow> destinations,
            List<ConnectionRow> connections,
            Stats.Queue queue,
            Failed failed) {}

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode arguments) {
        JsonFields.of(arguments, Set.of());
        List<Source> allSources = sources.list();
        List<Destination> allDestinations = destinations.list();
        List<Connection> allConnections = connections.list(null, null);
        Stats now = stats.now();
        Map<UUID, String> names =
                allDestinations.stream()
                        .collect(Collectors.toMap(Destination::getId, Destination::getName));
        Overview overview =
                new Overview(
                        allSources.stream().map(source -> rowOf(publicUrl, source)).toList(),
                        allDestinations.stream()
                                .map(destination ->
                                        new DestinationRow(
                                                destination.getId(),
                                                destination.getName(),
                                                destination.getUrl(),
                                                destination.isPaused()))
                                .toList(),
                        allConnections.stream()
                                .map(connection ->
                                        new ConnectionRow(
                                                connection.getId(),
                                                connection.getName(),
                                                connection.getSource().getId(),
                                                connection.getDestination().getId(),
                                                connection.isEnabled()))
                                .toList(),
                        now.queue(),
                        new Failed(
                                now.failed().total(),
                                now.failed().byDestination().stream()
                                        .map(at ->
                                                new FailedAt(
                                                        at.destinationId(),
                                                        names.get(at.destinationId()),
                                                        at.count(),
                                                        at.firstFailedAt(),
                                                        at.lastFailedAt()))
                                        .toList()));
        return new Answer(summaryOf(overview), overview);
    }

    static SourceRow rowOf(PublicUrl publicUrl, Source source) {
        return new SourceRow(
                source.getId(),
                source.getName(),
                source.getSlug(),
                ingestUrlOf(publicUrl, source),
                source.getVerifier(),
                source.isEnabled());
    }

    /** Where the webhooks of a source are sent. */
    static String ingestUrlOf(PublicUrl publicUrl, Source source) {
        return publicUrl.value() + "/in/" + source.getSlug();
    }

    private static String summaryOf(Overview overview) {
        Stats.Queue queue = overview.queue();
        return ("%s, %s and %s. Deliveries: %d waiting, %d being sent, %d waiting for a retry, %d"
                        + " failed.")
                .formatted(
                        count(overview.sources().size(), "source"),
                        count(overview.destinations().size(), "destination"),
                        count(overview.connections().size(), "connection"),
                        queue.pending(),
                        queue.inFlight(),
                        queue.retrying(),
                        overview.failed().total());
    }

    /** A count of things in words: {@code 1 source}, {@code 2 sources}, {@code 0 deliveries}. */
    static String count(long count, String thing) {
        if (count == 1) {
            return count + " " + thing;
        }
        return count
                + " "
                + (thing.endsWith("y")
                        ? thing.substring(0, thing.length() - 1) + "ies"
                        : thing + "s");
    }
}
