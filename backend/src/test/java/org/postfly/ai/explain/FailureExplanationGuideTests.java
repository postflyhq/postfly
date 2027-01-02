package org.postfly.ai.explain;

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
import org.postfly.delivery.DiagnosisService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the guides say about an explanation of a failure is what the code does: the example of an
 * answer in the guide to the API, and the numbers there and in the guide to the AI features.
 */
class FailureExplanationGuideTests {

    private static final Path AI_GUIDE = Path.of("..", "docs", "ai.md");

    private static final String SECTION = "### An explanation of a failure";

    @Test
    void guideToTheApiShowsAnAnswerWithTheFieldsOfTheAnswer() {
        List<String> blocks = guide().codeBlocks(SECTION, "json");
        assertThat(blocks).hasSize(1);
        JsonNode example = JsonMapper.shared().readTree(blocks.getFirst());

        assertThat(example.propertyNames())
                .containsExactlyElementsOf(fieldsOf(FailureExplanationView.class));
        assertThat(FailureExplanations.CONFIDENCES)
                .contains(example.get("confidence").stringValue());
        assertThat(example.get("suggestedFixes").size())
                .isBetween(1, FailureExplanations.FIXES_MAX);
        JsonNode sent = example.get("sent");
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).propertyNames())
                .containsExactlyElementsOf(fieldsOf(AiDisclosure.class));
        assertThat(sent.get(0).get("prompt").stringValue())
                .isEqualTo(FailureExplanations.SYSTEM.name());
        assertThat(FailureExplanations.SYSTEM.text()).startsWith(start(sent.get(0), "system"));
        assertThat(start(sent.get(0), "user")).isEqualTo(FailureExplanations.ASKED);
    }

    @Test
    void numbersOfTheGuidesAreThoseOfTheCode() throws IOException {
        String api = flat(guide().section(SECTION));
        assertThat(api)
                .contains("at most %d characters each".formatted(FailureExplanations.WORDS_MAX))
                .contains("at most %d fixes".formatted(FailureExplanations.FIXES_MAX))
                .contains(
                        "`confidence` is `%s`, `%s` or `%s`"
                                .formatted(FailureExplanations.CONFIDENCES.toArray()));

        assumeTrue(Files.exists(AI_GUIDE), "docs/ai.md is not next to the backend folder");
        String ai =
                flat(
                        ApiGuide.of(Files.readString(AI_GUIDE))
                                .section("## An explanation of a failure"));
        assertThat(ai)
                .contains(
                        "the latest %d attempts of the delivery"
                                .formatted(FailureExplanations.ATTEMPTS))
                .contains(
                        "in the %d hours up to the latest attempt"
                                .formatted(DiagnosisService.RECENT.toHours()));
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
