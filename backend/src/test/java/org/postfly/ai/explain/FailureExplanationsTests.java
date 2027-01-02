package org.postfly.ai.explain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What of a text about a destination goes to the model, and what is shown of an answer. */
class FailureExplanationsTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    @Test
    void addressKeepsItsSchemeAndItsHostAlone() {
        assertThat(
                        FailureExplanations.withoutPaths(
                                "Refused at https://user:pw@Hooks.Example.test:8443/in/a_Tk9?x=1#y,"
                                        + " and at HTTP://10.0.0.7/z."))
                .isEqualTo("Refused at https://Hooks.Example.test, and at http://10.0.0.7.");
        assertThat(FailureExplanations.withoutPaths("(see http://[::1]:9000/path)"))
                .isEqualTo("(see http://[::1])");
        assertThat(FailureExplanations.withoutPaths("\"https://a.test/b\" and 'http://c.test'"))
                .isEqualTo("\"https://a.test\" and 'http://c.test'");
        assertThat(FailureExplanations.withoutPaths("No address here: ftp://a.test/b"))
                .isEqualTo("No address here: ftp://a.test/b");
    }

    @Test
    void addressWithoutAHostIsLeftOutAsAWhole() {
        assertThat(FailureExplanations.withoutPaths("At https://%zz/secret_Vq83 it failed."))
                .isEqualTo("At [address] it failed.");
        assertThat(FailureExplanations.withoutPaths("At https:///only/a/path it failed."))
                .isEqualTo("At [address] it failed.");
    }

    @Test
    void answerIsShownWithoutSpacesAroundItsTextsAndCut() {
        String emoji = "😀";
        String cutInside = "a".repeat(FailureExplanations.WORDS_MAX - 1) + emoji;
        JsonNode answer =
                JSON.createObjectNode()
                        .put("summary", "  Short.\n")
                        .put("likelyCause", cutInside)
                        .put("confidence", "medium")
                        .set(
                                "suggestedFixes",
                                JSON.readTree(
                                        "[\" \", \"One.\", \"\", \"Two. \", \"3\", \"4\","
                                                + " \"5\", \"6\"]"));

        JsonNode shown = FailureExplanations.shown(answer);

        assertThat(shown.get("summary").stringValue()).isEqualTo("Short.");
        // Never half of a character: the emoji is two chars, and the cut falls between them.
        assertThat(shown.get("likelyCause").stringValue())
                .isEqualTo("a".repeat(FailureExplanations.WORDS_MAX - 1) + "…");
        assertThat(shown.get("suggestedFixes"))
                .isEqualTo(JSON.readTree("[\"One.\", \"Two.\", \"3\", \"4\", \"5\"]"));
        assertThat(shown.get("confidence").stringValue()).isEqualTo("medium");
    }
}
