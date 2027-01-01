package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * Keeps the guide to the agents, {@code docs/agents/mcp.md}, honest: its table has every tool of
 * the MCP server with the scope that a key needs for it, and its numbers are those of the code.
 */
@IntegrationTest
class McpGuideTests {

    private static final Path GUIDE = Path.of("../docs/agents/mcp.md");

    /** A row of the table of tools: its name, what it does, and the scope. */
    private static final Pattern ROW =
            Pattern.compile(
                    "^\\| `([a-z_]+)` \\| [^|\n]+\\. \\| `([a-z]+)` \\|$", Pattern.MULTILINE);

    @Autowired private ToolCalls calls;

    @Value("${postfly.mcp.max-body-bytes}")
    private int maxBodyBytes;

    private String guide;

    /** The guide with each run of white space as one space. */
    private String prose;

    @BeforeEach
    void readTheGuide() throws IOException {
        // The file is there in a checkout of the repository, which is where the tests run.
        assumeTrue(Files.exists(GUIDE), "docs/agents/mcp.md is not next to the backend folder");
        guide = Files.readString(GUIDE);
        prose = guide.replaceAll("\\s+", " ");
    }

    @Test
    void tableHasEveryToolWithTheScopeThatItNeeds() {
        int start = guide.indexOf("\n## Tools\n");
        assertThat(start).as("the section of the tools").isNotNegative();
        String section = guide.substring(start, guide.indexOf("\n## ", start + 1));
        Map<String, String> inTheGuide = new TreeMap<>();
        Matcher row = ROW.matcher(section);
        while (row.find()) {
            assertThat(inTheGuide.put(row.group(1), row.group(2))).as(row.group(1)).isNull();
        }
        Map<String, String> tools = new TreeMap<>();
        calls.all().forEach(tool -> tools.put(tool.spec().name(), tool.spec().scope().value()));

        assertThat(inTheGuide).isEqualTo(tools);
        assertThat(Collections.frequency(section.lines().toList(), "|---|---|---|")).isEqualTo(1);
    }

    @Test
    void bulkRetryIsAsTheGuideSays() {
        assertThat(prose)
                .contains(
                        "gives a token that starts with `%s`".formatted(BulkRetryTool.TOKEN_PREFIX))
                .contains(
                        "A token is good once, for %d minutes,"
                                .formatted(BulkRetryTool.VALID_FOR.toMinutes()))
                .contains("with the code `%s`".formatted(BulkRetryTool.CONFIRMATION_INVALID))
                .contains(
                        "One call retries up to %,d deliveries, the oldest first."
                                .formatted(BulkRetryTool.MAX_CONFIRMED));
    }

    @Test
    void numbersOfTheGuideAreThoseOfTheCode() {
        assertThat(prose)
                .contains(
                        "An agent that calls more than %d tools in a minute with one key"
                                .formatted(ToolCallLimit.CALLS_A_MINUTE))
                .contains(
                        "the latest revision of the protocol, %s,"
                                .formatted(
                                        io.modelcontextprotocol.modern.McpSchema
                                                .LATEST_PROTOCOL_VERSION))
                .contains(
                        "from %s on"
                                .formatted(
                                        McpServers.HANDSHAKE_REVISIONS.stream()
                                                .sorted()
                                                .findFirst()
                                                .orElseThrow()))
                .contains("`%s`, %d KiB by default".formatted(GetEventTool.MAX_BODY_BYTES, 8));
        assertThat(maxBodyBytes).isEqualTo(8 * 1024);
    }
}
