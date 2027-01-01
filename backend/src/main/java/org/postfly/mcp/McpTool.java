package org.postfly.mcp;

import java.util.Map;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.ApiException;
import org.postfly.common.InvalidInputException;
import tools.jackson.databind.JsonNode;

/**
 * A tool of the MCP server. Every tool is a bean, and the servers of both eras of the protocol
 * offer each one to a caller whose key has the scope that the tool takes ({@link ToolCalls}).
 *
 * <p>A tool is written for a model: its name says what it does, its description when to use it and
 * where its limits are, and its arguments have tight bounds. It is not a copy of a request of the
 * API. What it changes goes through the services that the API uses, so that it is checked and noted
 * in the audit log in the same way.
 */
public interface McpTool {

    /** What the tool is, as the servers list it. */
    Spec spec();

    /**
     * Does what the tool does. It runs as the agent that called it, whose key has the scope.
     *
     * @param arguments what the call was given, a JSON object, also when it was given nothing
     * @throws InvalidInputException if an argument cannot be used. The agent is told why.
     * @throws ApiException if the call cannot be done, such as for an id that names nothing. The
     *     agent is told why.
     */
    Answer call(JsonNode arguments);

    /**
     * What a tool is.
     *
     * @param name what the tool is called, in snake case, as a model calls it
     * @param title the name of the tool in words, for a person
     * @param description what the tool does and when to use it, for a model
     * @param scope what a key must be allowed to do for the tool: {@code read} for a tool that
     *     changes nothing
     * @param hints what the tool does to the world, for a client that asks before a call
     * @param inputSchema the JSON Schema of the arguments
     */
    record Spec(
            String name,
            String title,
            String description,
            ApiKeyScope scope,
            Hints hints,
            Map<String, Object> inputSchema) {

        public Spec {
            inputSchema = Map.copyOf(inputSchema);
        }

        /** Whether the tool only reads. */
        public boolean readOnly() {
            return scope == ApiKeyScope.READ;
        }
    }

    /**
     * What a tool that changes something does to the world, as the protocol's annotations of a tool
     * say it. A client may ask before it calls a tool that is destructive or not idempotent.
     *
     * @param destructive whether it can undo or replace what was there, rather than only add
     * @param idempotent whether a second call with the same arguments does nothing more
     * @param openWorld whether it reaches beyond Postfly, such as a tool that sends webhooks to the
     *     destinations
     */
    record Hints(boolean destructive, boolean idempotent, boolean openWorld) {

        /** The hints of a tool that only reads. It reaches nothing outside Postfly. */
        public static final Hints READ_ONLY = new Hints(false, true, false);
    }

    /**
     * What a tool answers.
     *
     * @param summary one line in words about what it found or did, for a person and for a model
     * @param result what it found or did, as a JSON object, in camel case as the API names its
     *     fields
     */
    record Answer(String summary, Object result) {}
}
