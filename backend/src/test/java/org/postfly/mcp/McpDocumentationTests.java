package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

/**
 * Keeps what the guide to the settings says about the MCP server honest: its defaults and its limit
 * of calls must be those of the code.
 */
class McpDocumentationTests {

    private static final Path GUIDE = Path.of("../docs/configuration.md");

    private String guide;

    /** The section about the MCP server, with each run of white space as one space. */
    private String section;

    @BeforeEach
    void readTheGuide() throws IOException {
        // The file is there in a checkout of the repository, which is where the tests run.
        assumeTrue(Files.exists(GUIDE), "docs/configuration.md is not next to the backend folder");
        guide = Files.readString(GUIDE);
        int start = guide.indexOf("\n## The MCP server\n");
        assertThat(start).as("the section about the MCP server").isNotNegative();
        int end = guide.indexOf("\n## ", start + 1);
        section = guide.substring(start, end < 0 ? guide.length() : end).replaceAll("\\s+", " ");
    }

    @Test
    void defaultsOfTheGuideAreThoseOfTheApplication() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);

        assertThat(defaultInTheTable("POSTFLY_MCP_ENABLED"))
                .isEqualTo(environment.getProperty("postfly.mcp.enabled"));
        assertThat(defaultInTheTable(GetEventTool.MAX_BODY_BYTES))
                .isEqualTo(environment.getProperty("postfly.mcp.max-body-bytes"));
        assertThat(section)
                .contains("With `POSTFLY_MCP_ENABLED=false`, Postfly has no MCP server")
                .contains(
                        "up to `%s` bytes, and says whether it cut the rest. With `0` it shows"
                                        .formatted(GetEventTool.MAX_BODY_BYTES)
                                + " none of it.");
    }

    @Test
    void limitOfCallsIsThatOfTheCode() {
        assertThat(section)
                .contains(
                        "An agent that calls more than %d tools in a minute, with one key at one"
                                        .formatted(ToolCallLimit.CALLS_A_MINUTE)
                                + " instance, is told to wait.");
    }

    private String defaultInTheTable(String variable) {
        Matcher row =
                Pattern.compile("^\\| `" + variable + "` \\| `([^`]+)` \\|", Pattern.MULTILINE)
                        .matcher(guide);
        assertThat(row.find()).as("the row of " + variable).isTrue();
        return row.group(1);
    }
}
