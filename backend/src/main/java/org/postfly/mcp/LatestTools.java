package org.postfly.mcp;

import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository;
import io.modelcontextprotocol.modern.server.feature.ToolsPage;

/**
 * The tools of {@link ToolCalls}, as the server of the latest revision offers them. It lists the
 * tools that the caller may call. It finds a tool that the caller may not call too, so that the
 * call is refused by {@link ToolCalls}, which notes that, and not answered as a tool that is not
 * there. The list depends on the caller, so a client keeps it to itself ({@code private}).
 */
final class LatestTools implements McpSyncToolRepository {

    private final ToolCalls calls;

    LatestTools(ToolCalls calls) {
        this.calls = calls;
    }

    @Override
    public ToolsPage list(McpRequestContext context, String cursor) {
        return new ToolsPage(
                calls.visibleTo(McpServers.keyIn(context.transportContext())).stream()
                        .map(tool -> definitionOf(tool.spec()))
                        .toList(),
                null,
                null,
                McpSchema.CacheScope.PRIVATE);
    }

    @Override
    public McpSyncTool find(McpRequestContext context, String name) {
        return calls.named(name)
                .map(tool ->
                        McpSyncTool.of(
                                definitionOf(tool.spec()),
                                (call, request) ->
                                        McpSyncResponse.result(
                                                resultOf(
                                                        calls.call(
                                                                tool,
                                                                McpServers.keyIn(
                                                                        call.transportContext()),
                                                                request.arguments())))))
                .orElse(null);
    }

    private static McpSchema.Tool definitionOf(McpTool.Spec spec) {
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
        McpSchema.CallToolResult.Builder result = McpSchema.CallToolResult.builder();
        for (String text : outcome.text()) {
            result.addContent(McpSchema.TextContent.builder(text).build());
        }
        return result.structuredContent(outcome.result()).isError(outcome.error()).build();
    }
}
