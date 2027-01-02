package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postfly.ai.redact.RedactPath;
import org.postfly.ai.redact.Redaction;
import org.springframework.boot.diagnostics.FailureAnalysis;

class AiSettingsTests {

    @Test
    void featuresAreOffWhenNothingIsSet() {
        AiSettings settings = AiSettings.parse(Map.of());

        assertThat(settings.enabled()).isFalse();
        assertThat(settings.provider()).isNull();
        assertThat(settings.baseUrl()).isNull();
        assertThat(settings.model()).isNull();
        assertThat(settings.baseUrlHost()).isNull();
    }

    /** While the features are off, nothing else is read, not even a setting that is wrong. */
    @ParameterizedTest
    @ValueSource(strings = {"false", "FALSE", " false ", ""})
    void featuresThatAreOffReadNothingElse(String enabled) {
        Map<String, @Nullable String> set = new HashMap<>();
        set.put(AiSettings.ENABLED, enabled);
        set.put(AiSettings.PROVIDER, "somebody");
        set.put(AiSettings.BASE_URL, "ftp://user:password@example.test/?q#f");
        set.put(AiSettings.MODEL, "a model with spaces");
        set.put(AiSettings.TIMEOUT_MS, "soon");
        set.put(AiSettings.DAILY_REQUEST_LIMIT, "-1");
        set.put(AiSettings.INCLUDE_VALUES, "maybe");
        set.put(AiSettings.REDACT_PATHS, "customer.email");

        assertThat(AiSettings.parse(set)).isEqualTo(AiSettings.off());
    }

    @Test
    void featuresThatAreOnTakeTheDefaultsOfTheProvider() {
        AiSettings openAi = on(Map.of(AiSettings.PROVIDER, "openai"));
        AiSettings anthropic = on(Map.of(AiSettings.PROVIDER, "Anthropic"));

        assertThat(openAi.enabled()).isTrue();
        assertThat(openAi.provider()).isEqualTo(AiProvider.OPENAI);
        assertThat(openAi.baseUrl()).isEqualTo(URI.create("https://api.openai.com/v1"));
        assertThat(openAi.baseUrlHost()).isEqualTo("api.openai.com");
        assertThat(openAi.model()).isEqualTo("a-model");
        assertThat(openAi.timeout()).isEqualTo(Duration.ofMinutes(1));
        assertThat(openAi.dailyLimit()).isEqualTo(500);
        assertThat(openAi.redaction()).isEqualTo(Redaction.shapeOnly());
        assertThat(anthropic.provider()).isEqualTo(AiProvider.ANTHROPIC);
        assertThat(anthropic.baseUrl()).isEqualTo(URI.create("https://api.anthropic.com"));
    }

    @Test
    void baseUrlIsTakenWithoutTheSlashAtItsEnd() {
        AiSettings settings = on(Map.of(AiSettings.BASE_URL, "http://ollama.test:11434/v1/"));

        assertThat(settings.baseUrl()).isEqualTo(URI.create("http://ollama.test:11434/v1"));
        assertThat(settings.baseUrlHost()).isEqualTo("ollama.test:11434");
    }

    @Test
    void numbersAreTakenFromTheLeastToTheMost() {
        AiSettings least =
                on(Map.of(AiSettings.TIMEOUT_MS, "1000", AiSettings.DAILY_REQUEST_LIMIT, "1"));
        AiSettings most =
                on(
                        Map.of(
                                AiSettings.TIMEOUT_MS,
                                "600000",
                                AiSettings.DAILY_REQUEST_LIMIT,
                                "1000000"));

        assertThat(least.timeout()).isEqualTo(Duration.ofSeconds(1));
        assertThat(least.dailyLimit()).isEqualTo(1);
        assertThat(most.timeout()).isEqualTo(Duration.ofMinutes(10));
        assertThat(most.dailyLimit()).isEqualTo(1_000_000);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "POSTFLY_AI_ENABLED  | yes      | POSTFLY_AI_ENABLED must be true or false.",
                "POSTFLY_AI_PROVIDER | ''       | POSTFLY_AI_PROVIDER is not set. It is openai or"
                        + " anthropic.",
                "POSTFLY_AI_PROVIDER | ollama   | POSTFLY_AI_PROVIDER must be openai or anthropic.",
                "POSTFLY_AI_MODEL    | ''       | POSTFLY_AI_MODEL is not set. It is the name of"
                        + " the model, as the provider names it.",
                "POSTFLY_AI_MODEL    | 'a b'    | POSTFLY_AI_MODEL must be the name of a model: up"
                        + " to 200 characters, without spaces.",
                "POSTFLY_AI_TIMEOUT_MS | 999    | POSTFLY_AI_TIMEOUT_MS must be a whole number from"
                        + " 1000 to 600000.",
                "POSTFLY_AI_TIMEOUT_MS | 600001 | POSTFLY_AI_TIMEOUT_MS must be a whole number from"
                        + " 1000 to 600000.",
                "POSTFLY_AI_TIMEOUT_MS | 1.5e3  | POSTFLY_AI_TIMEOUT_MS must be a whole number from"
                        + " 1000 to 600000.",
                "POSTFLY_AI_DAILY_REQUEST_LIMIT | 0 | POSTFLY_AI_DAILY_REQUEST_LIMIT must be a"
                        + " whole number from 1 to 1000000.",
                "POSTFLY_AI_DAILY_REQUEST_LIMIT | 99999999999999999999 |"
                    + " POSTFLY_AI_DAILY_REQUEST_LIMIT must be a whole number from 1 to 1000000.",
                "POSTFLY_AI_INCLUDE_VALUES | yes | POSTFLY_AI_INCLUDE_VALUES must be true or"
                        + " false.",
                "POSTFLY_AI_REDACT_PATHS | '$.a, customer.email' | POSTFLY_AI_REDACT_PATHS"
                        + " cannot be used. Path 2 of the list cannot be read. A path is $ and then"
                        + " names and positions, such as $.customer.email or $.items[*].address,"
                        + " with commas between the paths.",
            })
    void settingThatCannotBeUsedStopsTheStartWithWhatIsWrong(
            String variable, String value, String message) {
        Map<String, @Nullable String> set = new HashMap<>();
        set.put(AiSettings.ENABLED, "true");
        set.put(AiSettings.PROVIDER, "openai");
        set.put(AiSettings.MODEL, "a-model");
        set.put(variable, value);

        assertThatThrownBy(() -> AiSettings.parse(set))
                .isInstanceOf(InvalidAiSettingException.class)
                .hasMessage(message);
    }

    @Test
    void valuesGoOnlyWhenTheSettingSaysSo() {
        AiSettings values =
                on(
                        Map.of(
                                AiSettings.INCLUDE_VALUES, "TRUE",
                                AiSettings.REDACT_PATHS, " $.customer.email ,$.items[*].address "));

        assertThat(values.redaction().includeValues()).isTrue();
        assertThat(values.redaction().paths())
                .extracting(RedactPath::text)
                .containsExactly("$.customer.email", "$.items[*].address");
        assertThat(values.toString()).contains("includeValues=true").contains("redactPaths=2");
    }

    /** The message about a base URL never repeats it: it can have a password in it. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "ftp://models.test/v1 | does not start with http:// or https://.",
                "http://user:s3cret@models.test | has a user name or a password in it. A key goes"
                        + " into POSTFLY_AI_API_KEY instead.",
                "http://models.test/v1?key=s3cret | has a query string, the part from the \"?\""
                        + " on.",
                "http://models.test/v1#s3cret | has a fragment, the part from the \"#\" on.",
                "http:///v1 | has no host name and port that can be used.",
                "http://models.test:99999 | has no host name and port that can be used.",
                "http://models test | is not an address that can be read.",
            })
    void baseUrlThatCannotBeUsedIsNotRepeated(String baseUrl, String what) {
        assertThatThrownBy(() -> on(Map.of(AiSettings.BASE_URL, baseUrl)))
                .isInstanceOf(InvalidAiSettingException.class)
                .hasMessage("POSTFLY_AI_BASE_URL " + what)
                .message()
                .doesNotContain("s3cret")
                .doesNotContain("models.test");
    }

    /** What the settings say of themselves has no path of the base URL, nor anything after it. */
    @Test
    void settingsShowTheHostOfTheBaseUrlAlone() {
        AiSettings settings =
                on(Map.of(AiSettings.BASE_URL, "https://gateway.test/v1/account-4Kp8/openai"));

        assertThat(settings.toString())
                .contains("gateway.test")
                .contains("a-model")
                .doesNotContain("account-4Kp8");
    }

    @Test
    void startThatIsRefusedSaysHowToSetTheFeatures() {
        InvalidAiSettingException refused =
                new InvalidAiSettingException("POSTFLY_AI_MODEL is not set.");
        FailureAnalysis analysis = new InvalidAiSettingFailureAnalyzer().analyze(refused);

        assertThat(analysis.getDescription()).isEqualTo("POSTFLY_AI_MODEL is not set.");
        assertThat(analysis.getAction())
                .contains("POSTFLY_AI_ENABLED=true\n")
                .contains("POSTFLY_AI_PROVIDER=openai\n")
                .contains("POSTFLY_AI_MODEL=")
                .contains("POSTFLY_AI_API_KEY=")
                .contains("POSTFLY_AI_BASE_URL")
                .contains("to start without the AI features.");
    }

    /** The features on, with a provider and a model unless the settings name others. */
    private static AiSettings on(Map<String, String> settings) {
        Map<String, @Nullable String> set = new HashMap<>(settings);
        set.put(AiSettings.ENABLED, "true");
        set.putIfAbsent(AiSettings.PROVIDER, "openai");
        set.putIfAbsent(AiSettings.MODEL, "a-model");
        return AiSettings.parse(set);
    }
}
