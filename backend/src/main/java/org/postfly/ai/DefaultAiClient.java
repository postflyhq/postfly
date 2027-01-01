package org.postfly.ai;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks the model, and holds what it answered to the schema. An answer that is no JSON, or does not
 * fit, is asked for once more, with the same prompt, so that what was sent is what the disclosure
 * shows.
 */
final class DefaultAiClient implements AiClient {

    /** The requests for one answer: the first, and one more when its answer cannot be used. */
    static final int MOST_REQUESTS = 2;

    private static final JsonMapper JSON =
            JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private final ModelCall call;
    private final String model;

    DefaultAiClient(ModelCall call, String model) {
        this.call = call;
        this.model = model;
    }

    @Override
    public AiAnswer generate(AiFeature feature, AiPrompt prompt, AnswerSchema schema) {
        long start = System.nanoTime();
        Long inputTokens = null;
        Long outputTokens = null;
        for (int request = 1; request <= MOST_REQUESTS; request++) {
            ModelCall.Reply reply = call.ask(prompt, schema);
            inputTokens = sum(inputTokens, reply.inputTokens());
            outputTokens = sum(outputTokens, reply.outputTokens());
            JsonNode answer = json(reply.text());
            if (answer != null && schema.fits(answer)) {
                return new AiAnswer(
                        answer,
                        reply.model() == null ? model : reply.model(),
                        Duration.ofNanos(System.nanoTime() - start),
                        request,
                        inputTokens,
                        outputTokens);
            }
        }
        throw new AiException(AiException.Reason.INVALID_ANSWER);
    }

    /**
     * The answer as JSON. A model on a server of one's own can put it in a block of Markdown, as it
     * writes JSON to a person, and that is taken too.
     */
    static @Nullable JsonNode json(String text) {
        String json = text.strip();
        if (json.startsWith("```") && json.endsWith("```") && json.length() >= 6) {
            json = json.substring(3, json.length() - 3);
            int newline = json.indexOf('\n');
            // The first line can name the language, as ```json does.
            if (newline >= 0 && json.substring(0, newline).strip().matches("[A-Za-z]*")) {
                json = json.substring(newline + 1);
            }
            json = json.strip();
        }
        try {
            JsonNode node = JSON.readTree(json);
            return node == null || node.isMissingNode() ? null : node;
        } catch (JacksonException e) {
            return null;
        }
    }

    private static @Nullable Long sum(@Nullable Long sum, @Nullable Long more) {
        if (more == null) {
            return sum;
        }
        return sum == null ? more : sum + more;
    }
}
