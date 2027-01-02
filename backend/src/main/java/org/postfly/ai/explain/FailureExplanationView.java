package org.postfly.ai.explain;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.ai.AiDisclosure;

/**
 * Why a delivery fails, in the words of a model, beside the diagnosis of Postfly, which it was
 * told.
 *
 * @param attemptCount how many attempts the delivery had when the model was asked
 * @param summary what happened, in a sentence or two
 * @param likelyCause what most likely causes it
 * @param suggestedFixes what to do about it, the most likely to help first
 * @param confidence how sure the model is: {@code low}, {@code medium} or {@code high}
 * @param cached whether it was kept from before, and no model was asked for it now
 * @param createdAt when the model answered it
 * @param model the model that answered, as the provider names it
 * @param durationMs how long it took, with the request that was tried again
 * @param requests how many requests went: 2 when the first answer could not be used
 * @param inputTokens how many tokens the requests had, if the provider said
 * @param outputTokens how many tokens the answers had, if the provider said
 * @param sent what went to the model
 */
public record FailureExplanationView(
        UUID deliveryId,
        int attemptCount,
        String summary,
        String likelyCause,
        List<String> suggestedFixes,
        @Schema(ref = FailureExplanationSchemas.CONFIDENCE) String confidence,
        boolean cached,
        Instant createdAt,
        String model,
        long durationMs,
        int requests,
        @Nullable Long inputTokens,
        @Nullable Long outputTokens,
        List<AiDisclosure> sent) {

    public FailureExplanationView {
        suggestedFixes = List.copyOf(suggestedFixes);
        sent = List.copyOf(sent);
    }

    /** Without the texts of the model and what was sent, which can repeat data of webhooks. */
    @Override
    public String toString() {
        return "FailureExplanationView[deliveryId=%s, model=%s, cached=%s]"
                .formatted(deliveryId, model, cached);
    }
}
