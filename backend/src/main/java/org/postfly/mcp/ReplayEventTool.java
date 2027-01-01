package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.list;
import static org.postfly.mcp.ToolSchemas.object;

import java.util.List;
import java.util.UUID;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.JsonFields;
import org.postfly.delivery.RedeliveryService;
import org.postfly.mcp.DeliveryRows.DeliveryRow;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code replay_event}: sends an event again, as {@code POST /api/events/{id}/replay} does, through
 * the connections of its source as they are now, or through those that the call names.
 */
@Component
class ReplayEventTool implements McpTool {

    static final String NAME = "replay_event";

    static final String EVENT_ID = "eventId";

    /** As the API names the field, which the service reads. */
    static final String CONNECTION_IDS = "connectionIds";

    /** More than a source has connections, as a rule. */
    static final int MAX_CONNECTIONS = 100;

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Replay an event",
                    """
                    Sends a webhook that Postfly received again: stores a new delivery through \
                    each enabled connection of its source, held against the filter rules that \
                    the connection has now, or through the connections that connectionIds names. \
                    The deliveries that there were stay as they are. Each call stores new \
                    deliveries, so call it once.\
                    """,
                    ApiKeyScope.WRITE,
                    new Hints(false, false, true),
                    object(
                            fields(
                                    EVENT_ID,
                                    id("The id of the event."),
                                    CONNECTION_IDS,
                                    list(
                                            "The ids of the connections of its source to send it"
                                                    + " through, also disabled ones. Left out, it"
                                                    + " goes through every enabled one.",
                                            MAX_CONNECTIONS,
                                            id("The id of a connection."))),
                            EVENT_ID));

    private final RedeliveryService redeliveries;

    ReplayEventTool(RedeliveryService redeliveries) {
        this.redeliveries = redeliveries;
    }

    /**
     * @param deliveries the new deliveries, one for each connection, those that its filter rules
     *     left out as {@code FILTERED}
     */
    record Replayed(UUID eventId, List<DeliveryRow> deliveries) {}

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        UUID id = Arguments.of(given, SPEC.inputSchema()).requiredId(EVENT_ID);
        ObjectNode body = ((ObjectNode) given).deepCopy();
        body.remove(EVENT_ID);
        List<DeliveryRow> stored =
                redeliveries
                        .replay(id, JsonFields.of(body, RedeliveryService.FIELDS_OF_A_REPLAY))
                        .orElseThrow(GetEventTool::noSuchEvent)
                        .stream()
                        .map(DeliveryRows::rowOf)
                        .toList();
        long filtered =
                stored.stream().filter(delivery -> delivery.state().equals("FILTERED")).count();
        return new Answer(
                "The event was replayed: %s, %d of them left out by filter rules."
                        .formatted(OverviewTool.count(stored.size(), "new delivery"), filtered),
                new Replayed(id, stored));
    }
}
