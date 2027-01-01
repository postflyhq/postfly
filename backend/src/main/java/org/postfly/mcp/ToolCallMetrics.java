package org.postfly.mcp;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * The metric of the MCP server: {@code postfly.mcp.tool.calls}, a counter by {@code tool} and by
 * {@code result}, which Prometheus reads as {@code postfly_mcp_tool_calls_total}. It is there for
 * every tool and result from the start, at 0. A label names a tool by its name and never holds an
 * argument.
 */
@Component
public class ToolCallMetrics {

    /** What came of a call of a tool. */
    enum Result {
        /** The tool did what it was asked. */
        OK,
        /** The tool did not do it: an argument could not be used, or named nothing. */
        INVALID,
        /** The key lacks the scope that the tool takes. */
        DENIED,
        /** The key called too many tools in the last minute ({@link ToolCallLimit}). */
        LIMITED,
        /** Postfly failed at it, because of a fault of its own. */
        ERROR;

        String label() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final MeterRegistry meters;

    /** The values of the label {@code result}. */
    public static List<String> results() {
        return Arrays.stream(Result.values()).map(Result::label).toList();
    }

    ToolCallMetrics(MeterRegistry meters) {
        this.meters = meters;
    }

    /** Puts the counters of these tools there, at 0. */
    void register(List<String> tools) {
        for (String tool : tools) {
            for (Result result : Result.values()) {
                counter(tool, result);
            }
        }
    }

    void counted(String tool, Result result) {
        counter(tool, result).increment();
    }

    private Counter counter(String tool, Result result) {
        return Counter.builder("postfly.mcp.tool.calls")
                .description("Calls of the tools of the MCP server at this instance")
                .tag("tool", tool)
                .tag("result", result.label())
                .register(meters);
    }
}
