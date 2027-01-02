package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * What the guide to the AI features says about the settings and the limits is what Postfly takes:
 * each of its examples is one that Postfly starts with, as the provider of its heading.
 */
class AiGuideTests {

    private static final Path GUIDE = Path.of("..", "docs", "ai.md");

    /** The example of each heading, and the provider that it is. */
    private static final Map<String, AiProvider> EXAMPLES =
            Map.of(
                    "### OpenAI", AiProvider.OPENAI,
                    "### Anthropic", AiProvider.ANTHROPIC,
                    "### OpenRouter", AiProvider.OPENAI,
                    "### Ollama, next to Postfly", AiProvider.OPENAI);

    private static final Pattern SETTING = Pattern.compile("([A-Z_]+)=(.*)");

    private String text;

    private String flat;

    @BeforeEach
    void readTheGuide() throws IOException {
        assumeTrue(Files.exists(GUIDE), "docs/ai.md is not next to the backend folder");
        text = Files.readString(GUIDE);
        flat = text.replaceAll("\\s+", " ");
    }

    @Test
    void everyExampleOfTheSettingsIsOneThatPostflyStartsWith() {
        Set<String> variables = new HashSet<>(AiSettingsConfig.PROPERTIES.keySet());
        variables.add(AiSettings.API_KEY);
        assertThat(headingsOf("## Turning them on"))
                .containsExactlyInAnyOrderElementsOf(EXAMPLES.keySet());

        EXAMPLES.forEach((heading, provider) -> {
            List<String> examples = blocks(section(heading), "");
            assertThat(examples).as(heading).hasSize(1);
            String example = examples.getFirst();
            Map<String, @Nullable String> settings = settingsOf(example);
            AiSettings parsed = AiSettings.parse(settings);
            String key = settings.get(AiSettings.API_KEY);

            assertThat(variables).as(heading).containsAll(settings.keySet());
            assertThat(parsed.enabled()).as(heading).isTrue();
            assertThat(parsed.provider()).as(heading).isEqualTo(provider);
            assertThat(AiApiKey.check(provider, key)).as(heading).isEqualTo(key);
            if (key != null) {
                assertThat(example)
                        .as("%s has its key in single quotes", heading)
                        .containsPattern("(?m)^" + AiSettings.API_KEY + "='[^']+'$");
            }
        });
        assertThat(settingsOf(blocks(section("### OpenRouter"), "").getFirst()))
                .containsEntry(AiSettings.BASE_URL, "https://openrouter.ai/api/v1");
        assertThat(settingsOf(blocks(section("### Ollama, next to Postfly"), "").getFirst()))
                .as("Ollama takes no key")
                .doesNotContainKey(AiSettings.API_KEY);
    }

    @Test
    void limitsOfTheGuideAreThoseOfTheCode() {
        assertThat(flat)
                .contains(
                        "A feature asks the model at most %d times a minute at an instance."
                                .formatted(AiFeatureLimit.REQUESTS_A_MINUTE))
                .contains(
                        "at all instances together: %d unless you set it."
                                .formatted(AiSettings.DEFAULT_DAILY_LIMIT))
                .contains("is asked for once more, with the same words, and that is a second");
    }

    /** The settings of an example, with a value in single quotes as Compose reads it. */
    private static Map<String, @Nullable String> settingsOf(String example) {
        Map<String, @Nullable String> settings = new LinkedHashMap<>();
        for (String line : example.strip().split("\n")) {
            Matcher setting = SETTING.matcher(line);
            assertThat(setting.matches()).as("a setting: %s", line).isTrue();
            String value = setting.group(2);
            if (value.length() > 1 && value.startsWith("'") && value.endsWith("'")) {
                value = value.substring(1, value.length() - 1);
            }
            assertThat(settings.put(setting.group(1), value)).as(line).isNull();
        }
        return settings;
    }

    /** The headings of the third level in a section. */
    private List<String> headingsOf(String heading) {
        List<String> headings = new ArrayList<>();
        for (String line : section(heading).split("\n")) {
            if (line.startsWith("### ")) {
                headings.add(line);
            }
        }
        return headings;
    }

    /** The text of a heading up to the next heading of its level or above. */
    private String section(String heading) {
        int start = text.indexOf("\n" + heading + "\n");
        assertThat(start).as("docs/ai.md has %s", heading).isNotNegative();
        int level = heading.indexOf(' ');
        int end = text.length();
        boolean inABlock = false;
        int at = start + heading.length() + 2;
        for (String line : text.substring(at).split("\n", -1)) {
            if (line.startsWith("```")) {
                inABlock = !inABlock;
            }
            Matcher next = Pattern.compile("^(#+) ").matcher(line);
            if (!inABlock && next.find() && next.group(1).length() <= level) {
                end = at;
                break;
            }
            at += line.length() + 1;
        }
        return text.substring(start + 1, Math.min(end, text.length()));
    }

    /** The code blocks of a text whose fence names a language, or none with {@code ""}. */
    private static List<String> blocks(String section, String language) {
        List<String> blocks = new ArrayList<>();
        StringBuilder block = null;
        boolean ours = false;
        for (String line : section.split("\n")) {
            if (block == null && line.startsWith("```")) {
                block = new StringBuilder();
                ours = line.equals("```" + language);
            } else if (block != null && line.equals("```")) {
                if (ours) {
                    blocks.add(block.toString());
                }
                block = null;
            } else if (block != null) {
                block.append(line).append('\n');
            }
        }
        return blocks;
    }
}
