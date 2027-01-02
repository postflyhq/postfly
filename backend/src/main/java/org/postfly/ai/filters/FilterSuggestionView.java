package org.postfly.ai.filters;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.postfly.ai.AiDisclosure;
import org.postfly.connections.FilterPreviewView;
import tools.jackson.databind.JsonNode;

/**
 * Filter rules that a model suggested for a description, which nothing saved: a connection gets
 * them only when they are saved as its own.
 *
 * @param filterRules the rules, as a connection takes them. Empty when the model said that the
 *     description cannot be done.
 * @param explanation what the rules deliver, in the words of the model
 * @param unsupported why the description cannot be done with filter rules, in the words of the
 *     model, or {@code null} when the rules do it
 * @param preview what the rules make of the most recent events of the source, or {@code null} when
 *     the model said that the description cannot be done
 * @param model the model that answered, as the provider names it
 * @param durationMs how long it took, with the request that was tried again
 * @param requests how many requests went: 2 when the first answer could not be used
 * @param inputTokens how many tokens the requests had, if the provider said
 * @param outputTokens how many tokens the answers had, if the provider said
 * @param sent what went to the model: the prompt, and the one that asked again with what was wrong
 *     with the rules of the first answer
 */
public record FilterSuggestionView(
        @Schema(ref = FilterSuggestionSchemas.FILTER_RULES) JsonNode filterRules,
        String explanation,
        @Nullable String unsupported,
        @Nullable FilterPreviewView preview,
        String model,
        long durationMs,
        int requests,
        @Nullable Long inputTokens,
        @Nullable Long outputTokens,
        List<AiDisclosure> sent) {

    /** Without the texts of the model and what was sent, which can repeat data of webhooks. */
    @Override
    public String toString() {
        return "FilterSuggestionView[model=%s, requests=%d]".formatted(model, requests);
    }
}
