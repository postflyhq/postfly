package org.postfly.connections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Keeps {@code docs/filters.md} honest about how many rules a connection can have, and about the
 * numbers of a test of rules. The limits are those of a connection, and so this is not with the
 * tests of the rules themselves.
 */
class FilterLimitsDocumentationTests {

    private static final Path GUIDE = Path.of("..", "docs", "filters.md");

    @Test
    void limitsInTheDocumentationAreTheOnesOfTheCode() throws IOException {
        // The file is there in a checkout of the repository, which is where the tests run.
        assumeTrue(Files.exists(GUIDE), "docs/filters.md is not next to the backend folder");

        assertThat(Files.readString(GUIDE))
                .contains(
                        "A connection can have up to %d rules. Written as JSON, the list can have"
                                        .formatted(ConnectionService.MAX_RULES)
                                + " up to %d bytes.".formatted(ConnectionService.MAX_RULES_BYTES));
    }

    /** The web UI tests the rules with what the API does when a test names no number. */
    @Test
    void testOfTheRulesHasTheNumbersOfThePreview() throws IOException {
        assumeTrue(Files.exists(GUIDE), "docs/filters.md is not next to the backend folder");

        assertThat(Files.readString(GUIDE).replaceAll("\\s+", " "))
                .contains(
                        "holds the rules against the %d most recent events of the source"
                                .formatted(FilterPreview.DEFAULT_SAMPLE_SIZE),
                        "links up to %d events of each kind".formatted(FilterPreview.SAMPLE_IDS));
    }
}
