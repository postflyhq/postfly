package org.postfly.ai;

import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicRetryableException;
import com.anthropic.errors.AnthropicServiceException;
import com.openai.errors.OpenAIInvalidDataException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIRetryableException;
import com.openai.errors.OpenAIServiceException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.postfly.ai.AiException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What an error of the SDK of a provider is to Postfly. The words of the error are never kept: the
 * SDKs put the answer of the provider into them, which can repeat a part of the key.
 */
final class ModelErrors {

    private static final Logger log = LoggerFactory.getLogger(ModelErrors.class);

    private ModelErrors() {}

    static AiException of(Throwable error) {
        boolean io = false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof OpenAIServiceException answered) {
                return answered(answered.statusCode(), answered.headers().values("retry-after"));
            }
            if (cause instanceof AnthropicServiceException answered) {
                return answered(answered.statusCode(), answered.headers().values("retry-after"));
            }
            if (cause instanceof OpenAIInvalidDataException
                    || cause instanceof AnthropicInvalidDataException) {
                return new AiException(Reason.INVALID_ANSWER);
            }
            if (cause instanceof InterruptedIOException) {
                return new AiException(Reason.TIMEOUT);
            }
            io |=
                    cause instanceof IOException
                            || cause instanceof OpenAIIoException
                            || cause instanceof AnthropicIoException
                            || cause instanceof OpenAIRetryableException
                            || cause instanceof AnthropicRetryableException;
        }
        if (io) {
            return new AiException(Reason.UNREACHABLE);
        }
        log.warn("A request to the model failed with {}", error.getClass().getName());
        throw new IllegalStateException(
                "A request to the model failed with " + error.getClass().getName());
    }

    private static AiException answered(int status, List<String> retryAfter) {
        Reason reason =
                switch (status) {
                    case 429, 529 -> Reason.RATE_LIMITED;
                    case 408, 504 -> Reason.TIMEOUT;
                    default -> Reason.REFUSED;
                };
        return new AiException(reason, status, seconds(retryAfter));
    }

    /** The wait of a {@code Retry-After} in seconds. A provider does not send a date. */
    private static @Nullable Duration seconds(List<String> values) {
        if (values.isEmpty() || !values.getFirst().strip().matches("\\d{1,6}")) {
            return null;
        }
        return Duration.ofSeconds(Long.parseLong(values.getFirst().strip()));
    }
}
