package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.list;
import static org.postfly.mcp.ToolSchemas.number;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.text;
import static org.postfly.mcp.ToolSchemas.truth;
import static org.postfly.mcp.ToolSchemas.wholeNumber;

import org.postfly.auth.ApiKeyScope;
import org.postfly.common.JsonFields;
import org.postfly.common.Names;
import org.postfly.connections.ConnectionService;
import org.postfly.connections.RetryPolicy;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code create_connection}: connects a source to a destination, as {@code POST /api/connections}
 * does, with its filter rules and its retry policy checked as the API checks them.
 */
@Component
class CreateConnectionTool implements McpTool {

    static final String NAME = "create_connection";

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Create a connection",
                    """
                    Connects a source to a destination: the webhooks of the source that match \
                    its filter rules are sent to the destination, with the retries of its retry \
                    policy. A source can have several connections, and a destination too.\
                    """,
                    ApiKeyScope.WRITE,
                    new Hints(false, false, false),
                    object(
                            fields(
                                    "sourceId",
                                    id("The id of the source."),
                                    "destinationId",
                                    id("The id of the destination."),
                                    "name",
                                    text("What the connection is called, if anything.", Names.MAX),
                                    "filterRules",
                                    ConnectionRows.filterRules(),
                                    "retryPolicy",
                                    object(
                                            fields(
                                                    RetryPolicy.MAX_ATTEMPTS,
                                                    wholeNumber(
                                                            "How many attempts a delivery gets.",
                                                            1,
                                                            RetryPolicy.MAX_ATTEMPTS_LIMIT),
                                                    RetryPolicy.SCHEDULE,
                                                    list(
                                                            "The wait before each retry, such as"
                                                                    + " 30s, 2m, 1h or 7d.",
                                                            RetryPolicy.MAX_WAITS,
                                                            text("A wait.", 10)),
                                                    RetryPolicy.JITTER,
                                                    number(
                                                            "How much a wait may be shorter, as a"
                                                                    + " part of it.",
                                                            0,
                                                            1),
                                                    RetryPolicy.RETRY_ON_4XX,
                                                    truth(
                                                            "Whether an answer with a 4xx status"
                                                                    + " is tried again."))),
                                    "enabled",
                                    truth("Whether it sends. true if left out.")),
                            "sourceId",
                            "destinationId"));

    private final ConnectionService connections;

    CreateConnectionTool(ConnectionService connections) {
        this.connections = connections;
    }

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        ConnectionRows.ConnectionResult connection =
                ConnectionRows.resultOf(
                        connections.create(
                                JsonFields.of(given, ToolSchemas.propertiesOf(SPEC.inputSchema()))),
                        connections);
        return new Answer("The connection was created.", connection);
    }
}
