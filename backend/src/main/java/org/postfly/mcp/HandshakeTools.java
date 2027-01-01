package org.postfly.mcp;

import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.List;

/**
 * The tools of {@link ToolCalls}, as the server of the revisions with the handshake offers them.
 * Which of them a caller sees is decided by the filter of that server. A caller that calls one by
 * name that it does not see is refused by {@link ToolCalls}, which notes that.
 */
final class HandshakeTools {

    private HandshakeTools() {}

    static List<SyncToolSpecification> of(ToolCalls calls) {
        return calls.all().stream().map(tool -> specificationOf(tool, calls)).toList();
    }

    private static SyncToolSpecification specificationOf(McpTool tool, ToolCalls calls) {
        McpTool.Spec spec = tool.spec();
        return SyncToolSpecification.builder()
                .tool(definitionOf(spec))
                .callHandler((context, request) ->
                        resultOf(calls.call(tool, McpServers.keyIn(context), request.arguments())))
                .build();
    }

    static McpSchema.Tool definitionOf(McpTool.Spec spec) {
        return McpSchema.Tool.builder(spec.name(), spec.inputSchema())
                .title(spec.title())
                .description(spec.description())
                .annotations(
                        McpSchema.ToolAnnotations.builder()
                                .title(spec.title())
                                .readOnlyHint(spec.readOnly())
                                .destructiveHint(spec.hints().destructive())
                                .idempotentHint(spec.hints().idempotent())
                                .openWorldHint(spec.hints().openWorld())
                                .build())
                .build();
    }

    private static McpSchema.CallToolResult resultOf(ToolCalls.Outcome outcome) {
        return McpSchema.CallToolResult.builder()
                .textContent(outcome.text())
                .structuredContent(outcome.result())
                .isError(outcome.error())
                .build();
    }
}
