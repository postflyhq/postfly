package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.ai.redact.RedactPath;
import org.postfly.ai.redact.Redactor;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Keeps what the guides say about the settings of the AI features the same as the code. */
class AiDocumentationTests {

    private static final Path SETTINGS = Path.of("..", "docs", "configuration.md");
    private static final Path API = Path.of("..", "docs", "api.md");

    private String settings;

    private MockEnvironment nothingSet;

    @BeforeEach
    void readTheGuideAndTheSettings() throws IOException {
        // The files are there in a checkout of the repository, which is where the tests run.
        assumeTrue(Files.exists(SETTINGS), "docs/ is not next to the backend folder");
        settings = Files.readString(SETTINGS);
        nothingSet = new MockEnvironment();
        new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .forEach(nothingSet.getPropertySources()::addLast);
    }

    @Test
    void everySettingIsInTheTableWithWhatItIsByItself() {
        Map<String, String> byThemselves = new HashMap<>();
        AiSettingsConfig.PROPERTIES.forEach((variable, property) ->
                byThemselves.put(variable, nothingSet.getProperty(property)));

        assertThat(byThemselves)
                .containsEntry(AiSettings.ENABLED, "false")
                .containsEntry(AiSettings.PROVIDER, "")
                .containsEntry(AiSettings.BASE_URL, "")
                .containsEntry(AiSettings.MODEL, "")
                .containsEntry(AiSettings.TIMEOUT_MS, "" + AiSettings.DEFAULT_TIMEOUT_MS)
                .containsEntry(AiSettings.DAILY_REQUEST_LIMIT, "" + AiSettings.DEFAULT_DAILY_LIMIT)
                .containsEntry(AiSettings.INCLUDE_VALUES, "false")
                .containsEntry(AiSettings.REDACT_PATHS, "");
        assertThat(settings)
                .contains(row(AiSettings.ENABLED, "`false`"))
                .contains(row(AiSettings.PROVIDER, "none"))
                .contains(row(AiSettings.BASE_URL, "the API of the provider"))
                .contains(row(AiSettings.API_KEY, "none"))
                .contains(row(AiSettings.MODEL, "none"))
                .contains(row(AiSettings.TIMEOUT_MS, "`60000` (1 minute)"))
                .contains(row(AiSettings.DAILY_REQUEST_LIMIT, "`500`"))
                .contains(row(AiSettings.INCLUDE_VALUES, "`false`"))
                .contains(row(AiSettings.REDACT_PATHS, "none"));
        assertThat(AiSettings.DEFAULT_TIMEOUT_MS).isEqualTo(60_000);
        // The key is read as it is, and never through application.yml (RawSettings).
        assertThat(nothingSet.getProperty("postfly.ai.api-key")).isNull();
        assertThat(AiSettingsConfig.PROPERTIES).doesNotContainKey(AiSettings.API_KEY);
    }

    @Test
    void guideSaysWhatTheSettingsTakeAsTheCodeHasIt() {
        String section = section().replaceAll("\\s+", " ");

        assertThat(section)
                .contains(
                        "`POSTFLY_AI_TIMEOUT_MS` is how long a request to the model may take, in"
                                + " milliseconds, from `%d` to `%d`."
                                        .formatted(
                                                AiSettings.LEAST_TIMEOUT_MS,
                                                AiSettings.MOST_TIMEOUT_MS))
                .contains(
                        "`POSTFLY_AI_DAILY_REQUEST_LIMIT` is how many requests may go to the model"
                                + " on a day, from `1` to `%d`."
                                        .formatted(AiSettings.MOST_DAILY_LIMIT))
                .contains(
                        "Left out, it is the API of the provider: `%s` or `%s`."
                                .formatted(
                                        AiProvider.OPENAI.defaultBaseUrl(),
                                        AiProvider.ANTHROPIC.defaultBaseUrl()))
                .contains("The base URL starts with `http://` or `https://`.")
                .contains("It can have a port and a path, and a slash at its end is left out.")
                .contains("no user name, no password, no query string and no fragment")
                .contains("Postfly does not start and says why")
                .contains("without spaces")
                .contains("a text is cut at %d characters".formatted(Redactor.TEXT_MAX));
        // The example of the guide is a list of paths that Postfly takes.
        Matcher example = Pattern.compile("such as `(\\$[^`]*)`").matcher(section);
        assertThat(example.find()).isTrue();
        assertThat(RedactPath.parseAll(example.group(1))).hasSize(2);
        assertThat(AiProvider.values()).hasSize(2);
    }

    /** The settings of the example turn the features on. */
    @Test
    void exampleOfTheGuideTurnsTheFeaturesOn() {
        Matcher block = Pattern.compile("```\\n(.*?)```", Pattern.DOTALL).matcher(section());
        assertThat(block.find()).as("the guide has an example").isTrue();
        Map<String, @Nullable String> set = new HashMap<>();
        for (String line : block.group(1).strip().split("\\n")) {
            set.put(line.substring(0, line.indexOf('=')), line.substring(line.indexOf('=') + 1));
        }

        AiSettings example = AiSettings.parse(set);

        assertThat(example.enabled()).isTrue();
        assertThat(example.provider()).isEqualTo(AiProvider.OPENAI);
        String key = set.remove(AiSettings.API_KEY);
        assertThat(AiSettingsConfig.PROPERTIES).containsKeys(set.keySet().toArray(String[]::new));
        // In single quotes, as the guide says, and a key that Postfly takes without them.
        assertThat(key).startsWith("'").endsWith("'");
        assertThat(AiApiKey.check(example.provider(), key.substring(1, key.length() - 1)))
                .isNotNull();
    }

    @Test
    void guideToTheApiShowsAnAnswerWithTheFieldsOfTheAnswer() throws IOException {
        Matcher shown =
                Pattern.compile("## AI\\n.*?```json\\n(.*?)```", Pattern.DOTALL)
                        .matcher(Files.readString(API));
        assertThat(shown.find()).as("the guide shows an answer").isTrue();
        JsonNode example = JsonMapper.shared().readTree(shown.group(1));
        List<String> fields = new ArrayList<>();
        example.propertyNames().forEach(fields::add);

        assertThat(fields)
                .containsExactlyElementsOf(
                        Arrays.stream(AiStatusView.class.getRecordComponents())
                                .map(component -> component.getName())
                                .toList());
        assertThat(AiProvider.of(example.get("provider").stringValue())).isPresent();
        assertThat(example.get("baseUrlHost").stringValue())
                .isEqualTo(
                        AiSettings.parse(
                                        Map.of(
                                                AiSettings.ENABLED, "true",
                                                AiSettings.PROVIDER,
                                                        example.get("provider").stringValue(),
                                                AiSettings.MODEL,
                                                        example.get("model").stringValue()))
                                .baseUrlHost());
        assertThat(example.get("dailyLimit").intValue()).isEqualTo(AiSettings.DEFAULT_DAILY_LIMIT);
    }

    @Test
    void guideToTheApiShowsWhatATestAnswersAndWhatItSends() throws IOException {
        Matcher shown =
                Pattern.compile("### A test of the model\\n.*?```json\\n(.*?)```", Pattern.DOTALL)
                        .matcher(Files.readString(API));
        assertThat(shown.find()).as("the guide shows an answer").isTrue();
        JsonNode example = JsonMapper.shared().readTree(shown.group(1));

        assertThat(example.propertyNames())
                .containsExactlyElementsOf(
                        Arrays.stream(AiTestView.class.getRecordComponents())
                                .map(component -> component.getName())
                                .toList());
        JsonNode sent = example.get("sent");
        assertThat(sent.propertyNames())
                .containsExactlyElementsOf(
                        Arrays.stream(AiDisclosure.class.getRecordComponents())
                                .map(component -> component.getName())
                                .toList());
        // What a test sends, and the start of its instructions.
        assertThat(sent.get("prompt").stringValue()).isEqualTo(AiTestController.SYSTEM.name());
        assertThat(sent.get("user").stringValue()).isEqualTo(AiTestController.MESSAGE);
        String system = sent.get("system").stringValue();
        assertThat(system).endsWith(" …");
        assertThat(AiTestController.SYSTEM.text())
                .startsWith(system.substring(0, system.length() - 2));
        assertThat(AiTestController.MESSAGE).contains(example.get("reply").stringValue());
    }

    private static String row(String variable, String byItself) {
        return "\n| `%s` | %s | ".formatted(variable, byItself);
    }

    /** The part of the guide about the AI features. */
    private String section() {
        int start = settings.indexOf("\n## The AI features\n");
        assertThat(start).as("the guide has the section").isNotNegative();
        return settings.substring(start, settings.indexOf("\n## ", start + 1));
    }
}
