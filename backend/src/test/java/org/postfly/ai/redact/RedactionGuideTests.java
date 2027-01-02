package org.postfly.ai.redact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.ApiGuide;
import org.postfly.common.Header;
import org.postfly.common.RedactedHeaders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the guide to the AI features says goes to a model of a webhook is what the redaction gives:
 * its examples of a body, the words of a secret in the name of a header, and its numbers.
 */
class RedactionGuideTests {

    private static final Path GUIDE = Path.of("../docs/ai.md");

    private static final JsonMapper JSON = JsonMapper.shared();

    private ApiGuide guide;

    private String flat;

    @BeforeEach
    void readTheGuide() throws IOException {
        assumeTrue(Files.exists(GUIDE), "docs/ai.md is not next to the backend folder");
        String text = Files.readString(GUIDE);
        guide = ApiGuide.of(text);
        flat = text.replaceAll("\\s+", " ");
    }

    @Test
    void shapeOfTheGuideIsWhatGoesOfItsWebhook() {
        List<String> blocks = guide.codeBlocks("### The shape of a body", "json");
        assertThat(blocks).hasSize(2);

        JsonNode sent =
                asRead(
                        new Redactor(Redaction.shapeOnly(), RedactedHeaders.parse(""))
                                .body(webhook()));

        assertThat(sent).isEqualTo(JSON.readTree(blocks.get(1)));
        // In the order in which the paths go, which is the order of the body.
        assertThat(JSON.readTree(blocks.get(1)).get("shape").propertyNames())
                .containsExactlyElementsOf(sent.get("shape").propertyNames());
    }

    @Test
    void valuesOfTheGuideAreWhatGoesOfItsWebhookWithItsPath() {
        List<String> blocks = guide.codeBlocks("### The values of a body", "json");
        assertThat(blocks).hasSize(1);
        Matcher path = Pattern.compile("`POSTFLY_AI_REDACT_PATHS=([^`]+)`").matcher(flat);
        assertThat(path.find()).as("the guide names a path").isTrue();

        JsonNode sent =
                asRead(
                        new Redactor(
                                        new Redaction(true, RedactPath.parseAll(path.group(1))),
                                        RedactedHeaders.parse(""))
                                .body(webhook()));

        assertThat(sent).isEqualTo(JSON.readTree(blocks.getFirst()));
    }

    /**
     * Two webhooks of GitHub, with the headers that it sends, the headers of its signature and the
     * types of event that its verifier names ({@code GitHubVerifierTests}).
     */
    @Test
    void sampleOfTheGuideIsWhatASuggestionIsToldOfItsWebhooks() {
        List<String> blocks = guide.codeBlocks("## A suggestion of filter rules", "json");
        assertThat(blocks).hasSize(1);
        WebhookSample sample =
                new WebhookSample(
                        new Redactor(Redaction.shapeOnly(), RedactedHeaders.parse("")),
                        List.of("X-Hub-Signature-256", "X-Hub-Signature"));
        for (String[] webhook :
                List.of(
                        new String[] {
                            "push",
                            """
                            {"ref": "refs/heads/main", "commits": [{"id": "0d1a26e", "message":
                             "Fix the build"}], "pusher": {"email": "dana@example.com"}}
                            """
                        },
                        new String[] {
                            "issues",
                            """
                            {"action": "opened", "issue": {"number": 7, "title": "Broken"}}
                            """
                        })) {
            List<Header> headers =
                    List.of(
                            new Header("Content-Type", "application/json"),
                            new Header("User-Agent", "GitHub-Hookshot/6f2a9c1"),
                            new Header("X-GitHub-Event", webhook[0]),
                            new Header("X-GitHub-Delivery", "72d3162e-cc78-11e3-81ab-4c9367dc0958"),
                            new Header("X-Hub-Signature-256", "sha256=" + "9f".repeat(32)));
            byte[] body = webhook[1].getBytes(StandardCharsets.UTF_8);
            sample.add(headers, body, Optional.of(webhook[0]));
        }

        assertThat(asRead(sample.toJson())).isEqualTo(JSON.readTree(blocks.getFirst()));
    }

    @Test
    void wordsOfASecretAreTheOnesOfTheRedaction() {
        String start = "a header whose name has one of the words";
        int from = flat.indexOf(start);
        assertThat(from).as(start).isNotNegative();

        assertThat(ApiGuide.literals(flat.substring(from, flat.indexOf("also when", from))))
                .containsExactlyInAnyOrderElementsOf(Redactor.SECRET_WORDS);
        assertThat(Redactor.SECRET_WORDS.stream().anyMatch("postfly-ack-token"::contains))
                .as("Postfly-Ack-Token has one of the words")
                .isTrue();
    }

    @Test
    void numbersOfTheGuideAreThoseOfTheRedaction() {
        assertThat(flat).contains("a text is cut at %d characters".formatted(Redactor.TEXT_MAX));
        assertThat(Redactor.SNIPPET_MAX_BYTES).isEqualTo(1024);
        assertThat(flat).contains("What a destination answered is always masked, and cut at 1 KB.");
    }

    /** What the model reads: the JSON as it is written, with its numbers as any other. */
    private static JsonNode asRead(JsonNode sent) {
        return JSON.readTree(JSON.writeValueAsString(sent));
    }

    /** The webhook of the guide, as its sender sent it: the text of its block. */
    private byte[] webhook() {
        String block = guide.codeBlocks("### The shape of a body", "json").getFirst();
        return block.strip().getBytes(StandardCharsets.UTF_8);
    }
}
