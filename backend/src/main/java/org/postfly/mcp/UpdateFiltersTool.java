package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.object;

import java.util.UUID;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.common.JsonFields;
import org.postfly.connections.ConnectionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code update_connection_filters}: replaces the filter rules of a connection, as a change of the
 * API that names {@code filterRules} alone does.
 */
@Component
class UpdateFiltersTool implements McpTool {

    static final String NAME = "update_connection_filters";

    static final String CONNECTION_ID = "connectionId";
    static final String FILTER_RULES = "filterRules";

    static final String NO_SUCH_CONNECTION_MESSAGE = "There is no connection with this id.";

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Change the filters of a connection",
                    """
                    Replaces the filter rules of a connection with these, as a whole: what the \
                    new rules leave out is gone. They count for the webhooks that arrive from \
                    now on, and for a replay.\
                    """,
                    ApiKeyScope.WRITE,
                    new Hints(true, true, false),
                    object(
                            fields(
                                    CONNECTION_ID,
                                    id("The id of the connection."),
                                    FILTER_RULES,
                                    ConnectionRows.filterRules()),
                            CONNECTION_ID,
                            FILTER_RULES));

    private final ConnectionService connections;

    UpdateFiltersTool(ConnectionService connections) {
        this.connections = connections;
    }

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        UUID id = Arguments.of(given, SPEC.inputSchema()).requiredId(CONNECTION_ID);
        ObjectNode change = ((ObjectNode) given).deepCopy();
        change.remove(CONNECTION_ID);
        ConnectionRows.ConnectionResult connection =
                connections
                        .update(id, JsonFields.of(change, java.util.Set.of(FILTER_RULES)))
                        .map(changed -> ConnectionRows.resultOf(changed, connections))
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.NOT_FOUND,
                                        ApiError.NOT_FOUND,
                                        NO_SUCH_CONNECTION_MESSAGE));
        return new Answer(
                "The connection has %s now."
                        .formatted(
                                OverviewTool.count(connection.filterRules().size(), "filter rule")),
                connection);
    }
}
