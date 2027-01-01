package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.object;

import java.util.UUID;
import org.postfly.auth.ApiKeyScope;
import org.postfly.destinations.DestinationService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code pause_destination} and {@code resume_destination}: stop and start the deliveries to a
 * destination, as {@code POST /api/destinations/{id}/pause} and {@code /resume} do.
 */
abstract class PauseDestinationTool implements McpTool {

    static final String DESTINATION_ID = "destinationId";

    private final DestinationService destinations;
    private final boolean pause;
    private final Spec spec;

    PauseDestinationTool(DestinationService destinations, boolean pause, Spec spec) {
        this.destinations = destinations;
        this.pause = pause;
        this.spec = spec;
    }

    static Spec spec(String name, String title, String description) {
        return new Spec(
                name,
                title,
                description,
                ApiKeyScope.WRITE,
                new Hints(false, true, false),
                object(fields(DESTINATION_ID, id("The id of the destination.")), DESTINATION_ID));
    }

    @Override
    public Spec spec() {
        return spec;
    }

    @Override
    public Answer call(JsonNode given) {
        UUID id = Arguments.of(given, spec.inputSchema()).requiredId(DESTINATION_ID);
        DestinationRows.DestinationResult destination =
                destinations
                        .setPaused(id, pause)
                        .map(DestinationRows::resultOf)
                        .orElseThrow(DestinationService::noSuchDestination);
        return new Answer(
                pause
                        ? "%s is paused: nothing is sent to it until it is resumed."
                                .formatted(destination.name())
                        : "%s is resumed: what waits for it is sent again."
                                .formatted(destination.name()),
                destination);
    }

    @Component
    static class Pause extends PauseDestinationTool {

        static final String NAME = "pause_destination";

        Pause(DestinationService destinations) {
            super(
                    destinations,
                    true,
                    spec(
                            NAME,
                            "Pause a destination",
                            """
                            Stops the deliveries to a destination: they wait, and none fails, \
                            until the destination is resumed. Webhooks keep arriving and are \
                            stored. Pausing one that is paused changes nothing.\
                            """));
        }
    }

    @Component
    static class Resume extends PauseDestinationTool {

        static final String NAME = "resume_destination";

        Resume(DestinationService destinations) {
            super(
                    destinations,
                    false,
                    spec(
                            NAME,
                            "Resume a destination",
                            """
                            Starts the deliveries to a paused destination again: what waited for \
                            it is sent. Resuming one that is not paused changes nothing.\
                            """));
        }
    }
}
