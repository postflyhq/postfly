package org.postfly.ai;

import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * What came of what a feature asked of the model, for the metrics and the audit log: never what was
 * sent or answered.
 *
 * @param reason why there is no answer, or {@code null} if there is one, and for a fault
 * @param fault whether Postfly failed at it, by a fault of its own
 * @param status the status with which the provider answered, if it answered with an error
 * @param duration how long it took, with the request that was tried again
 * @param requests how many requests went to the model: 0 when a limit held it back
 * @param inputTokens how many tokens the requests had, if the provider said
 * @param outputTokens how many tokens the answers had, if the provider said
 */
record AiOutcome(
        AiException.@Nullable Reason reason,
        boolean fault,
        @Nullable Integer status,
        Duration duration,
        int requests,
        @Nullable Long inputTokens,
        @Nullable Long outputTokens) {

    /** The result in the metrics for an answer. */
    static final String OK = "ok";

    /** The result in the metrics for a fault of Postfly. */
    static final String ERROR = "error";

    static AiOutcome answered(AiAnswer answer) {
        return new AiOutcome(
                null,
                false,
                null,
                answer.duration(),
                answer.requests(),
                answer.inputTokens(),
                answer.outputTokens());
    }

    static AiOutcome failed(
            AiException failure,
            Duration duration,
            int requests,
            @Nullable Long inputTokens,
            @Nullable Long outputTokens) {
        return new AiOutcome(
                failure.reason(),
                false,
                failure.status(),
                duration,
                requests,
                inputTokens,
                outputTokens);
    }

    static AiOutcome faulted(
            Duration duration,
            int requests,
            @Nullable Long inputTokens,
            @Nullable Long outputTokens) {
        return new AiOutcome(null, true, null, duration, requests, inputTokens, outputTokens);
    }

    /** Whether the model gave an answer that can be used. */
    boolean ok() {
        return reason == null && !fault;
    }

    /** {@value #OK}, the {@link AiException.Reason#value() reason}, or {@value #ERROR}. */
    String result() {
        if (fault) {
            return ERROR;
        }
        return reason == null ? OK : reason.value();
    }
}
