package org.postfly.ai;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * What a model answered, as JSON that fits the schema that it was asked for.
 *
 * @param value the answer
 * @param model the model that answered, as the provider names it
 * @param duration how long it took, with the request that was tried again
 * @param requests how many requests went to the model: 2 when the first answer could not be used
 * @param inputTokens how many tokens the requests had, if the provider said
 * @param outputTokens how many tokens the answers had, if the provider said
 */
public record AiAnswer(
        JsonNode value,
        String model,
        Duration duration,
        int requests,
        @Nullable Long inputTokens,
        @Nullable Long outputTokens) {

    /** Without the answer, which can repeat data of webhooks. */
    @Override
    public String toString() {
        return "AiAnswer[model=%s, duration=%s, requests=%d, inputTokens=%s, outputTokens=%s]"
                .formatted(model, duration, requests, inputTokens, outputTokens);
    }
}
