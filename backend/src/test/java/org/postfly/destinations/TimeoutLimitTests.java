package org.postfly.destinations;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postfly.common.InvalidInputException;
import org.postfly.common.JsonFields;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

/** The longest timeout that a destination can have, as the setting gives it. */
class TimeoutLimitTests {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(DestinationsConfig.class);

    @Test
    void longestTimeoutIsTenMinutesUnlessTheSettingSaysOtherwise() {
        runner.run(context ->
                assertThat(context.getBean(TimeoutLimit.class).maxMs()).isEqualTo(600_000));
    }

    @ParameterizedTest
    @ValueSource(ints = {10_000, 45_000, 3_600_000})
    void settingIsTheLongestTimeout(int maxMs) {
        runner.withPropertyValues("postfly.delivery.max-timeout-ms=" + maxMs)
                .run(context ->
                        assertThat(context.getBean(TimeoutLimit.class).maxMs()).isEqualTo(maxMs));
    }

    @ParameterizedTest
    @ValueSource(longs = {9_999, 3_600_001, 0, -1, 99_999_999_999L})
    void startupFailsWithALongestTimeoutThatTheSettingCannotHave(long maxMs) {
        runner.withPropertyValues("postfly.delivery.max-timeout-ms=" + maxMs)
                .run(context ->
                        assertThat(context)
                                .getFailure()
                                .rootCause()
                                .isInstanceOf(InvalidTimeoutLimitException.class)
                                .hasMessage(
                                        "POSTFLY_DELIVERY_MAX_TIMEOUT_MS must be a whole number"
                                                + " from 10000 to 3600000. It is "
                                                + maxMs
                                                + "."));
    }

    @Test
    void failureSaysWhatToSet() {
        InvalidTimeoutLimitException failure = null;
        try {
            TimeoutLimit.of(5_000);
        } catch (InvalidTimeoutLimitException e) {
            failure = e;
        }
        assertThat(failure).isNotNull();

        FailureAnalysis analysis = new InvalidTimeoutLimitFailureAnalyzer().analyze(failure);

        assertThat(analysis.getDescription())
                .isEqualTo(
                        "POSTFLY_DELIVERY_MAX_TIMEOUT_MS must be a whole number from 10000 to"
                                + " 3600000. It is 5000.");
        assertThat(analysis.getAction())
                .isEqualTo(
                        "Set POSTFLY_DELIVERY_MAX_TIMEOUT_MS to a number of milliseconds from 10000"
                                + " (10 seconds) to 3600000 (an hour), or leave it out for 600000"
                                + " (10 minutes).");
    }

    @Test
    void timeoutOfADestinationThatIsCreatedWithoutOneFitsEveryLongestTimeout() {
        assertThat(new Destination("Billing", "https://billing.test").getTimeoutMs())
                .isEqualTo(TimeoutLimit.LEAST_MS);
    }

    @Test
    void destinationIsNotGivenALongerTimeoutThanTheSettingAllows() {
        // Nothing is stored: the timeout is refused before that.
        DestinationService service =
                new DestinationService(
                        null, new AnyUrl(), null, null, null, new TimeoutLimit(45_000));
        JsonFields fields =
                JsonFields.of(
                        JsonMapper.shared()
                                .readTree(
                                        """
                                        {"name": "Billing", "url": "https://billing.test",
                                         "timeoutMs": 45001}
                                        """),
                        DestinationService.FIELDS);

        assertThatThrownBy(() -> service.create(fields))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("The value of timeoutMs must be a whole number from 100 to 45000.");
    }

    @Test
    void guidesSayWhatTheSettingIs() throws IOException {
        Path docs = Path.of("..", "docs");
        assumeTrue(Files.exists(docs), "docs/ is not next to the backend folder");
        String configuration = Files.readString(docs.resolve("configuration.md"));
        String deliveries = Files.readString(docs.resolve("deliveries.md"));
        String api = Files.readString(docs.resolve("api.md"));
        MockEnvironment defaults = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(defaults.getPropertySources()::addLast);

        assertThat(defaults.getProperty("postfly.delivery.max-timeout-ms"))
                .isEqualTo(String.valueOf(TimeoutLimit.DEFAULT_MS));
        assertThat(new ClassPathResource("application.yml").getContentAsString(UTF_8))
                .contains("${" + TimeoutLimit.VARIABLE + ":" + TimeoutLimit.DEFAULT_MS + "}");
        assertThat(configuration)
                .contains(
                        "| `%s` | `%d` (10 minutes) |"
                                .formatted(TimeoutLimit.VARIABLE, TimeoutLimit.DEFAULT_MS))
                .contains(
                        "from %d, the timeout of a new destination, to\n%d, an hour."
                                .formatted(TimeoutLimit.LEAST_MS, TimeoutLimit.MOST_MS));
        assertThat(deliveries).contains("up to 10 minutes, or what");
        assertThat(api).contains("`100` to `%d`, unless".formatted(TimeoutLimit.DEFAULT_MS));
    }

    /** A sender that can make a request for every URL, and is asked nothing else here. */
    private static final class AnyUrl implements DestinationSender {

        @Override
        public Optional<String> problemWithUrl(String url) {
            return Optional.empty();
        }

        @Override
        public Optional<String> problemWithHeaders(byte[] json) {
            return Optional.empty();
        }

        @Override
        public TestResult sendTest(Destination destination) {
            throw new UnsupportedOperationException();
        }
    }
}
