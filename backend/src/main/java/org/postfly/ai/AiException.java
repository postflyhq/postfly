package org.postfly.ai;

import java.time.Duration;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Why a model gave no answer that can be used. The message is Postfly's own and never the words of
 * the provider, which can repeat a part of the key or of what was sent.
 */
public final class AiException extends RuntimeException {

    public enum Reason {
        /** No connection to the provider, or no answer to the request. */
        UNREACHABLE("The AI provider is unreachable."),
        /** No answer within {@code POSTFLY_AI_TIMEOUT_MS}. */
        TIMEOUT("The AI provider did not answer in time."),
        /** The provider answered with an error, such as a key that it does not take. */
        REFUSED("The AI provider refused the request."),
        /** The provider has too many requests of this key: it answered 429. */
        RATE_LIMITED("The AI provider has too many requests right now."),
        /** The answer was no JSON that fits the schema, also when it was asked again. */
        INVALID_ANSWER("The model returned an invalid answer."),
        /** {@code POSTFLY_AI_DAILY_REQUEST_LIMIT} went to the model today. */
        DAILY_LIMIT("The daily AI limit is reached."),
        /** The feature asked more than its limit of requests a minute, at this instance. */
        FEATURE_LIMIT("This AI feature has too many requests right now.");

        private final String message;

        Reason(String message) {
            this.message = message;
        }

        /** The name in the metrics and in the audit log, such as {@code invalid_answer}. */
        public String value() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final Reason reason;
    private final @Nullable Integer status;
    private final @Nullable Duration retryAfter;

    AiException(Reason reason, @Nullable Integer status, @Nullable Duration retryAfter) {
        super(reason.message, null, false, false);
        this.reason = reason;
        this.status = status;
        this.retryAfter = retryAfter;
    }

    AiException(Reason reason) {
        this(reason, null, null);
    }

    public Reason reason() {
        return reason;
    }

    /** The status with which the provider answered, if it answered with an error. */
    public @Nullable Integer status() {
        return status;
    }

    /** How long to wait before the next request, if it is known. */
    public @Nullable Duration retryAfter() {
        return retryAfter;
    }
}
