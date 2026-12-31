package org.postfly.retention;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

/**
 * Keeps what the guides say about old events honest: the defaults, the size of a batch and the
 * values that they show must be those of the code.
 */
class RetentionDocumentationTests {

    private static final Path ROOT = Path.of("..");
    private static final Path GUIDE = ROOT.resolve("docs/configuration.md");
    private static final Pattern IN_BACKTICKS = Pattern.compile("`([^`]+)`");

    private String guide;

    /** The section about old events, with each run of white space as one space. */
    private String section;

    /** The section about old entries of the audit log, alike. */
    private String auditSection;

    @BeforeEach
    void readTheGuide() throws IOException {
        // The file is there in a checkout of the repository, which is where the tests run.
        assumeTrue(Files.exists(GUIDE), "docs/configuration.md is not next to the backend folder");
        guide = Files.readString(GUIDE);
        int start = guide.indexOf("\n## Old events\n");
        assertThat(start).as("the section about old events").isNotNegative();
        int end = guide.indexOf("\n## ", start + 1);
        section = flat(guide.substring(start, end < 0 ? guide.length() : end));
        int auditStart = guide.indexOf("\n## Old entries of the audit log\n");
        assertThat(auditStart).as("the section about old entries").isNotNegative();
        int auditEnd = guide.indexOf("\n## ", auditStart + 1);
        auditSection = flat(guide.substring(auditStart, auditEnd < 0 ? guide.length() : auditEnd));
    }

    @Test
    void defaultsOfTheGuideAreThoseOfTheApplication() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);
        String days = environment.getProperty("postfly.retention.days");

        assertThat(defaultInTheTable(RetentionSettings.DAYS)).isEqualTo(days);
        assertThat(defaultInTheTable(RetentionSettings.TIME))
                .isEqualTo(environment.getProperty("postfly.retention.time"));
        assertThat(section)
                .contains(
                        "keeps an event for `POSTFLY_RETENTION_DAYS` days after it arrived, "
                                + days
                                + " unless you change it.");
        String auditDays = environment.getProperty("postfly.retention.audit-days");
        assertThat(defaultInTheTable(RetentionSettings.AUDIT_DAYS)).isEqualTo(auditDays);
        assertThat(auditSection)
                .contains(
                        "for `POSTFLY_AUDIT_RETENTION_DAYS` days after it was noted, "
                                + auditDays
                                + " unless you change it.");
    }

    @Test
    void sizeOfABatchIsThatOfTheCode() {
        assertThat(section)
                .contains(
                        String.format(
                                Locale.ROOT,
                                "deleted %,d at a time, the oldest first",
                                Retention.BATCH_SIZE));
        assertThat(auditSection)
                .contains(
                        String.format(
                                Locale.ROOT,
                                "The entries go %,d at a time, the oldest first",
                                Retention.BATCH_SIZE));
    }

    @Test
    void valuesThatTheGuideShowsAreTaken() {
        for (String time : inBackticksAfter("`POSTFLY_RETENTION_TIME` is hours and minutes")) {
            assertThatCode(() -> RetentionSettings.of(30, 30, time))
                    .as(time)
                    .doesNotThrowAnyException();
        }
        Matcher large = Pattern.compile("such as (\\d+) for ten years").matcher(section);
        assertThat(large.find()).isTrue();
        int days = Integer.parseInt(large.group(1));
        assertThatCode(() -> new RetentionSettings(days, days, LocalTime.NOON))
                .doesNotThrowAnyException();
    }

    /** The README and the guide to the API name the default, which is that of the code. */
    @Test
    void otherGuidesNameTheDefault() throws IOException {
        String days = defaultInTheTable(RetentionSettings.DAYS);

        assertThat(flat(Files.readString(ROOT.resolve("README.md"))))
                .contains("It deletes events after " + days + " days");
        String api = flat(Files.readString(ROOT.resolve("docs/api.md")));
        assertThat(api).contains("[the setting](configuration.md#old-events) says, " + days);
        assertThat(api)
                .contains(
                        "[the setting](configuration.md#old-entries-of-the-audit-log) says, "
                                + defaultInTheTable(RetentionSettings.AUDIT_DAYS)
                                + " days unless it is changed");
    }

    private String defaultInTheTable(String variable) {
        Matcher row =
                Pattern.compile("^\\| `" + variable + "` \\| `([^`]+)` \\|", Pattern.MULTILINE)
                        .matcher(guide);
        assertThat(row.find()).as("the row of " + variable).isTrue();
        return row.group(1);
    }

    /** The values in backticks in the rest of the sentence that starts so. */
    private List<String> inBackticksAfter(String start) {
        int from = section.indexOf(start);
        assertThat(from).as(start).isNotNegative();
        String rest = section.substring(from + start.length(), section.indexOf('.', from));
        List<String> values = new ArrayList<>();
        Matcher quoted = IN_BACKTICKS.matcher(rest);
        while (quoted.find()) {
            values.add(quoted.group(1));
        }
        assertThat(values).as("the values of the sentence").isNotEmpty();
        return values;
    }

    private static String flat(String text) {
        return text.replaceAll("\\s+", " ");
    }
}
