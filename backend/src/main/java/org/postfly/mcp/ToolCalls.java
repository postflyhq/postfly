package org.postfly.mcp;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.postfly.audit.AuditAction;
import org.postfly.audit.AuditLog;
import org.postfly.auth.ApiKeyHolder;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.common.Faults;
import org.postfly.common.InvalidInputException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls the tools of the MCP server, for the servers of both eras of the protocol, so that a call
 * is the same whichever era the agent speaks. Before a tool runs, the key that the agent sent must
 * have the scope that the tool takes, and must not have called too many tools in the last minute
 * ({@link ToolCallLimit}). The tool runs as the agent ({@link McpAgent}).
 *
 * <p>Every call is noted in the audit log as {@code mcp.tool_call}, with the name of the tool, the
 * names of its arguments and never their values, and how long it took: what it did ({@code ok}),
 * also when it refused an argument (the details have its {@code toolError}), a call for which the
 * key lacks the scope ({@code denied}), and one that Postfly failed at ({@code error}). A call that
 * the limit refused is not noted: it did nothing, and the limit is there so that an agent in a loop
 * does not keep the database busy. What a tool changes is noted by the service that changes it, as
 * for a request of the API.
 */
@Component
public class ToolCalls {

    /** What the agent is told when its key lacks the scope that a tool takes. */
    static final String INSUFFICIENT_SCOPE = "insufficient_scope";

    static final String INSUFFICIENT_SCOPE_MESSAGE =
            "This API key may not use the tool %s. It takes a key with the scope %s.";

    /** What the agent is told when its key called too many tools in the last minute. */
    static final String RATE_LIMITED = "rate_limited";

    static final String RATE_LIMITED_MESSAGE =
            "This API key called more than %d tools in the last minute. Try again in %d seconds.";

    static final String INTERNAL_ERROR_MESSAGE =
            "Postfly could not do this because of a fault of its own. Its log says more.";

    /** The name in the details of an error that Postfly was asked for, for a key without one. */
    static final String SCOPE = "scope";

    static final String RETRY_AFTER_SECONDS = "retryAfterSeconds";

    private static final Logger log = LoggerFactory.getLogger(ToolCalls.class);

    private final Map<String, McpTool> tools = new LinkedHashMap<>();
    private final AuditLog audit;
    private final ToolCallLimit limit;
    private final ToolCallMetrics metrics;
    private final JsonMapper json;

    ToolCalls(
            List<McpTool> tools,
            AuditLog audit,
            ToolCallLimit limit,
            ToolCallMetrics metrics,
            JsonMapper json) {
        for (McpTool tool : tools) {
            if (this.tools.put(tool.spec().name(), tool) != null) {
                throw new IllegalStateException("Two tools are called " + tool.spec().name());
            }
        }
        this.audit = audit;
        this.limit = limit;
        this.metrics = metrics;
        this.json = json;
        metrics.register(List.copyOf(this.tools.keySet()));
    }

    /**
     * What came of a call.
     *
     * @param text what the agent reads: the summary and the result as JSON, or the message of an
     *     error
     * @param result the result as a JSON object, or the error in the form of the API
     * @param error whether the tool did not do what it was asked
     */
    public record Outcome(List<String> text, Map<String, Object> result, boolean error) {}

    /** Every tool, in the order in which the servers list them. */
    public List<McpTool> all() {
        return List.copyOf(tools.values());
    }

    /** The tools that a key may call: those whose scope it has. */
    public List<McpTool> visibleTo(@Nullable ApiKeyHolder key) {
        return tools.values().stream()
                .filter(tool -> key != null && key.may(tool.spec().scope()))
                .toList();
    }

    /** The tool with this name, whether the caller may call it or not. */
    public Optional<McpTool> named(String name) {
        return Optional.ofNullable(tools.get(name));
    }

    /**
     * Calls a tool for the agent that sent this key.
     *
     * @param key the key of the agent, or {@code null} if the request was let in without one, which
     *     the security of {@code /mcp} does not allow
     * @param arguments what the tool was given, or {@code null} for nothing
     */
    public Outcome call(
            McpTool tool, @Nullable ApiKeyHolder key, @Nullable Map<String, ?> arguments) {
        McpTool.Spec spec = tool.spec();
        if (key == null) {
            // Not reached: nothing lets a request to /mcp in without a key.
            return failed(ApiError.UNAUTHENTICATED, "The MCP server takes an API key.", Map.of());
        }
        Set<String> named = argumentNames(spec, arguments);
        if (!limit.take(key.keyId())) {
            metrics.counted(spec.name(), ToolCallMetrics.Result.LIMITED);
            long seconds = limit.untilNext(key.keyId()).toSeconds();
            return failed(
                    RATE_LIMITED,
                    RATE_LIMITED_MESSAGE.formatted(ToolCallLimit.CALLS_A_MINUTE, seconds),
                    Map.of(RETRY_AFTER_SECONDS, seconds));
        }
        McpAgent agent = new McpAgent(key);
        if (!key.may(spec.scope())) {
            String scope = spec.scope().value();
            note(() ->
                    audit.denied(
                            agent.actor(),
                            AuditAction.MCP_TOOL_CALL,
                            null,
                            Map.of(
                                    AuditLog.TOOL,
                                    spec.name(),
                                    AuditLog.ARGUMENTS,
                                    List.copyOf(named),
                                    AuditLog.SCOPE,
                                    scope)));
            metrics.counted(spec.name(), ToolCallMetrics.Result.DENIED);
            return failed(
                    INSUFFICIENT_SCOPE,
                    INSUFFICIENT_SCOPE_MESSAGE.formatted(spec.name(), scope),
                    Map.of(SCOPE, scope));
        }
        long start = System.nanoTime();
        SecurityContext before = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(contextOf(agent));
        try {
            McpTool.Answer answer =
                    tool.call(json.valueToTree(arguments == null ? Map.of() : arguments));
            Map<String, Object> result = objectOf(answer.result());
            noteCall(agent, spec, named, start, null);
            metrics.counted(spec.name(), ToolCallMetrics.Result.OK);
            return new Outcome(
                    List.of(answer.summary(), json.writeValueAsString(result)), result, false);
        } catch (InvalidInputException e) {
            noteCall(agent, spec, named, start, ApiError.INVALID_INPUT);
            metrics.counted(spec.name(), ToolCallMetrics.Result.INVALID);
            return failed(
                    ApiError.INVALID_INPUT, e.getMessage(), Map.of(ApiError.FIELD, e.field()));
        } catch (ApiException e) {
            noteCall(agent, spec, named, start, e.code());
            metrics.counted(spec.name(), ToolCallMetrics.Result.INVALID);
            return failed(e.code(), e.getMessage(), e.details());
        } catch (RuntimeException e) {
            if (Faults.isOfTheDatabase(e)) {
                log.error(
                        "The tool {} failed. The database failed: {}", spec.name(), Faults.kind(e));
            } else {
                log.error("The tool {} failed, by a fault in Postfly", spec.name(), e);
            }
            note(() ->
                    audit.error(
                            agent.actor(),
                            AuditAction.MCP_TOOL_CALL,
                            null,
                            details(spec, named, start, null)));
            metrics.counted(spec.name(), ToolCallMetrics.Result.ERROR);
            return failed(ApiError.INTERNAL_ERROR, INTERNAL_ERROR_MESSAGE, Map.of());
        } finally {
            SecurityContextHolder.setContext(before);
        }
    }

    /** Notes a call that the tool answered, also with an error about what it was given. */
    private void noteCall(
            McpAgent agent,
            McpTool.Spec spec,
            Set<String> named,
            long start,
            @Nullable String toolError) {
        note(() ->
                audit.ok(
                        agent.actor(),
                        AuditAction.MCP_TOOL_CALL,
                        null,
                        details(spec, named, start, toolError)));
    }

    private static Map<String, Object> details(
            McpTool.Spec spec, Set<String> named, long start, @Nullable String toolError) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AuditLog.TOOL, spec.name());
        details.put(AuditLog.ARGUMENTS, List.copyOf(named));
        details.put(AuditLog.DURATION_MS, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        if (toolError != null) {
            details.put(AuditLog.TOOL_ERROR, toolError);
        }
        return details;
    }

    /**
     * Notes a call in the audit log. The agent gets its answer also when the audit log cannot note
     * it: what the tool changed was noted with the change, in its transaction.
     */
    private static void note(Runnable entry) {
        try {
            entry.run();
        } catch (RuntimeException e) {
            // Not its words: they can repeat the row.
            log.warn("The audit log could not note a call of a tool: {}", e.getClass().getName());
        }
    }

    /**
     * The names of the arguments that the call was given and that the tool takes. A name that the
     * tool does not take is anything that the agent wrote, and is left out: the call is refused for
     * it.
     */
    private static Set<String> argumentNames(
            McpTool.Spec spec, @Nullable Map<String, ?> arguments) {
        Set<String> names = new TreeSet<>();
        if (arguments != null
                && spec.inputSchema().get("properties") instanceof Map<?, ?> properties) {
            for (String name : arguments.keySet()) {
                if (properties.containsKey(name)) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    private static SecurityContext contextOf(McpAgent agent) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(agent, null, List.of()));
        return context;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> objectOf(Object result) {
        JsonNode tree = json.valueToTree(result);
        if (!tree.isObject()) {
            throw new IllegalStateException("A tool answered something other than an object");
        }
        return json.convertValue(tree, Map.class);
    }

    private static Outcome failed(String code, String message, Map<String, ?> details) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        error.put("details", Map.copyOf(details));
        return new Outcome(List.of(message), Map.of("error", error), true);
    }
}
