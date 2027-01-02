package org.postfly.ai;

import java.time.Duration;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks the model, and holds what it answered to the schema. An answer that is no JSON, or does not
 * fit, is asked for once more, with the same prompt, so that what was sent is what the disclosure
 * shows. An answer that fits but fails the check of its feature is asked for once more with the
 * prompt that the check makes, which the feature shows. Every question goes through the guards: the
 * limits before, and the notes after, whatever came of it.
 */
final class DefaultAiClient implements AiClient {

    /** The requests for one answer: the first, and one more when its answer cannot be used. */
    static final int MOST_REQUESTS = 2;

    private static final JsonMapper JSON =
            JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private final ModelCall call;
    private final String model;
    private final AiGuards guards;

    DefaultAiClient(ModelCall call, String model, AiGuards guards) {
        this.call = call;
        this.model = model;
        this.guards = guards;
    }

    @Override
    public AiAnswer generate(
            AiFeature feature, AiPrompt prompt, AnswerSchema schema, AnswerCheck check) {
        long start = System.nanoTime();
        int requests = 0;
        Long inputTokens = null;
        Long outputTokens = null;
        AiAnswer answer = null;
        AiPrompt asking = prompt;
        try {
            guards.admit(feature);
            while (answer == null) {
                if (requests == MOST_REQUESTS) {
                    throw new AiException(AiException.Reason.INVALID_ANSWER);
                }
                guards.reserve();
                requests++;
                ModelCall.Reply reply = call.ask(asking, schema);
                inputTokens = sum(inputTokens, reply.inputTokens());
                outputTokens = sum(outputTokens, reply.outputTokens());
                JsonNode value = json(reply.text());
                if (value == null || !schema.fits(value)) {
                    continue;
                }
                Optional<String> problem = check.problemOf(value);
                if (problem.isPresent()) {
                    if (requests < MOST_REQUESTS) {
                        asking = check.again(asking, value, problem.get());
                    }
                    continue;
                }
                answer =
                        new AiAnswer(
                                value,
                                reply.model() == null ? model : reply.model(),
                                since(start),
                                requests,
                                inputTokens,
                                outputTokens);
            }
        } catch (AiException e) {
            guards.over(
                    feature,
                    prompt,
                    AiOutcome.failed(e, since(start), requests, inputTokens, outputTokens));
            throw e;
        } catch (RuntimeException e) {
            try {
                guards.over(
                        feature,
                        prompt,
                        AiOutcome.faulted(since(start), requests, inputTokens, outputTokens));
            } catch (RuntimeException more) {
                e.addSuppressed(more);
            }
            throw e;
        }
        guards.over(feature, prompt, AiOutcome.answered(answer));
        return answer;
    }

    private static Duration since(long start) {
        return Duration.ofNanos(System.nanoTime() - start);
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
