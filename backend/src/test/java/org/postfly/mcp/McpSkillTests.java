package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Keeps the skill for those who use Postfly, {@code skills/postfly/SKILL.md}, honest about the MCP
 * server: its table has every tool with the scope that a key needs for it, and a bulk retry is
 * confirmed in the time that the server gives.
 */
@IntegrationTest
class McpSkillTests {

    private static final Path SKILL = Path.of("../skills/postfly/SKILL.md");

    /** A row of the table of tools: its name, what it is for, and the scope. */
    private static final Pattern ROW =
            Pattern.compile(
                    "^\\| `([a-z_]+)` \\| [^|\n]+\\. \\| `([a-z]+)` \\|$", Pattern.MULTILINE);

    @Autowired private ToolCalls calls;

    private String skill;

    @BeforeEach
    void readTheSkill() throws IOException {
        assumeTrue(Files.exists(SKILL), "skills/postfly is not next to the backend folder");
        skill = Files.readString(SKILL);
    }

    @Test
    void tableHasEveryToolWithTheScopeThatItNeeds() {
        int start = skill.indexOf("\n## Tools\n");
        assertThat(start).as("the section of the tools").isNotNegative();
        String section = skill.substring(start, skill.indexOf("\n## ", start + 1));
        Map<String, String> inTheSkill = new TreeMap<>();
        Matcher row = ROW.matcher(section);
        while (row.find()) {
            assertThat(inTheSkill.put(row.group(1), row.group(2))).as(row.group(1)).isNull();
        }
        Map<String, String> tools = new TreeMap<>();
        calls.all().forEach(tool -> tools.put(tool.spec().name(), tool.spec().scope().value()));

        assertThat(inTheSkill).isEqualTo(tools);
    }

    @Test
    void bulkRetryIsConfirmedInTheTimeThatTheServerGives() {
        assertThat(skill.replaceAll("\\s+", " "))
                .contains(
                        "Call `%s` without `confirmationToken` first."
                                .formatted(BulkRetryTool.NAME))
                .contains("within %d minutes.".formatted(BulkRetryTool.VALID_FOR.toMinutes()));
    }
}
