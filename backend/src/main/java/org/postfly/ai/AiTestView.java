package org.postfly.ai;

import org.jspecify.annotations.Nullable;

/**
 * What came of a test of the connection to the model: that it answered, with what and how fast.
 *
 * @param model the model that answered, as the provider names it
 * @param durationMs how long it took, with the request that was tried again
 * @param requests how many requests went: 2 when the first answer could not be used
 * @param inputTokens how many tokens the requests had, if the provider said
 * @param outputTokens how many tokens the answers had, if the provider said
 * @param reply the word that the model answered, at most {@value AiTestController#REPLY_MAX}
 *     characters of it
 * @param sent what went to the model
 */
public record AiTestView(
        String model,
        long durationMs,
        int requests,
        @Nullable Long inputTokens,
        @Nullable Long outputTokens,
        String reply,
        AiDisclosure sent) {}
