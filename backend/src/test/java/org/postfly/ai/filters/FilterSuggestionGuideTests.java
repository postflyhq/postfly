package org.postfly.ai.filters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.postfly.ApiGuide;
import org.postfly.ai.AiDisclosure;
import org.postfly.connections.FilterPreview;
import org.postfly.connections.FilterPreviewView;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the guides say about a suggestion of filter rules is what the code does: the example of an
 * answer in the guide to the API, and the numbers there and in the guide to the AI features.
 */
class FilterSuggestionGuideTests {

    private static final Path AI_GUIDE = Path.of("..", "docs", "ai.md");

    @Test
    void guideToTheApiShowsAnAnswerWithTheFieldsOfTheAnswer() {
        ApiGuide guide = guide();
        List<String> blocks = guide.codeBlocks("### A suggestion of filter rules", "json");
        assertThat(blocks).hasSize(1);
        JsonNode example = JsonMapper.shared().readTree(blocks.getFirst());

        assertThat(example.propertyNames())
                .containsExactlyElementsOf(fieldsOf(FilterSuggestionView.class));
        assertThat(example.get("preview").propertyNames())
                .containsExactlyElementsOf(fieldsOf(FilterPreviewView.class));
        // Rules that a connection can have.
        assertThat(FilterPreview.checked(example.get("filterRules")).size()).isEqualTo(2);
        JsonNode sent = example.get("sent");
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).propertyNames())
                .containsExactlyElementsOf(fieldsOf(AiDisclosure.class));
        assertThat(sent.get(0).get("prompt").stringValue())
                .isEqualTo(FilterSuggestions.SYSTEM.name());
        assertThat(FilterSuggestions.SYSTEM.text()).startsWith(start(sent.get(0), "system"));
        assertThat(start(sent.get(0), "user")).isEqualTo(FilterSuggestions.DESCRIBED);
    }

    @Test
    void numbersOfTheGuidesAreThoseOfTheCode() throws IOException {
        String api = flat(guide().section("### A suggestion of filter rules"));
        assertThat(api)
                .contains("the %d most recent webhooks".formatted(FilterSuggestions.WEBHOOKS))
                .contains(
                        "up to %d characters".formatted(FilterSuggestionController.DESCRIPTION_MAX))
                .contains("at most %d characters".formatted(FilterSuggestions.WORDS_MAX))
                .contains("the %d most recent events".formatted(FilterPreview.DEFAULT_SAMPLE_SIZE));

        assumeTrue(Files.exists(AI_GUIDE), "docs/ai.md is not next to the backend folder");
        String ai =
                flat(
                        ApiGuide.of(Files.readString(AI_GUIDE))
                                .section("## A suggestion of filter rules"));
        assertThat(ai)
                .contains("the %d most recent events".formatted(FilterPreview.DEFAULT_SAMPLE_SIZE))
                .contains("the %d most recent webhooks".formatted(FilterSuggestions.WEBHOOKS))
                .contains("up to 64 letters, digits and `._:-`")
                .contains(
                        "up to %d types go"
                                .formatted(org.postfly.ai.redact.WebhookSample.MAX_EVENT_TYPES));
    }

    private static ApiGuide guide() {
        assumeTrue(ApiGuide.read().isPresent(), "docs/api.md is not next to the backend folder");
        return ApiGuide.read().orElseThrow();
    }

    private static List<String> fieldsOf(Class<? extends Record> type) {
        return Arrays.stream(type.getRecordComponents()).map(field -> field.getName()).toList();
    }

    /** The start of a text that the guide cuts with an ellipsis. */
    private static String start(JsonNode disclosure, String part) {
        String text = disclosure.get(part).stringValue();
        assertThat(text).endsWith(" …");
        return text.substring(0, text.length() - 2);
    }

    private static String flat(String text) {
        return text.replaceAll("\\s+", " ");
    }
}
