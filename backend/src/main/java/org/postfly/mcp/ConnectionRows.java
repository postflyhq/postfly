package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.anyObject;
import static org.postfly.mcp.ToolSchemas.list;

import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.connections.Connection;
import org.postfly.connections.ConnectionService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/** A connection as the tools that change one answer it, and the schema of its filter rules. */
final class ConnectionRows {

    private ConnectionRows() {}

    /** The schema of the filter rules of a connection, for a model. */
    static Map<String, Object> filterRules() {
        return list(
                """
                The filter rules: an event is sent when every rule matches. A rule looks at the \
                JSON body with "path" (JSONPath to one value, such as "$.type") or at a header \
                with "header", and compares with "op": eq, neq, in, contains, exists, gt, gte, lt \
                or lte, and "value". For example [{"path": "$.type", "op": "eq", "value": \
                "invoice.paid"}]. An empty list sends every event.\
                """,
                ConnectionService.MAX_RULES,
                anyObject("A filter rule."));
    }

    /**
     * @param name what it is called, or {@code null}
     * @param filterRules its filter rules, an empty list for none
     * @param retryPolicy its retry policy with every field written out
     */
    record ConnectionResult(
            UUID id,
            @Nullable String name,
            UUID sourceId,
            UUID destinationId,
            JsonNode filterRules,
            JsonNode retryPolicy,
            boolean enabled) {}

    static ConnectionResult resultOf(Connection connection, ConnectionService connections) {
        JsonNode rules = connection.getFilterRules();
        return new ConnectionResult(
                connection.getId(),
                connection.getName(),
                // The ids are there without loading the source and the destination.
                connection.getSource().getId(),
                connection.getDestination().getId(),
                rules == null ? JsonNodeFactory.instance.arrayNode() : rules,
                connections.retryPolicyOf(connection),
                connection.isEnabled());
    }
}
