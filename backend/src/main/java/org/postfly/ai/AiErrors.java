package org.postfly.ai;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.postfly.common.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/**
 * How the API answers a question to the model that got no answer: in Postfly's words, with the
 * status of what happened. A limit of Postfly is {@code 429}, as the caller can ask again later. A
 * provider that failed is {@code 502}, {@code 503} or {@code 504}: the server that Postfly asked
 * failed, and not Postfly itself, so this is no fault of Postfly.
 */
public final class AiErrors {

    /** The AI features are off. */
    public static final String DISABLED = "ai_disabled";

    /** The name in the details of the status with which the provider answered. */
    public static final String STATUS = "status";

    /** The name in the details of how long to wait before asking again. */
    public static final String RETRY_AFTER_SECONDS = "retryAfterSeconds";

    private AiErrors() {}

    /** The code of the API for a reason, such as {@code ai_unreachable}. */
    public static String codeOf(AiException.Reason reason) {
        return "ai_" + reason.value();
    }

    /** The status of the API for a reason. */
    public static HttpStatus statusOf(AiException.Reason reason) {
        return switch (reason) {
            case UNREACHABLE, REFUSED, INVALID_ANSWER -> HttpStatus.BAD_GATEWAY;
            case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case RATE_LIMITED -> HttpStatus.SERVICE_UNAVAILABLE;
            case DAILY_LIMIT, FEATURE_LIMIT -> HttpStatus.TOO_MANY_REQUESTS;
        };
    }

    /** The answer of the API to a question that got no answer. */
    public static ApiException of(AiException failure) {
        Map<String, Object> details = new HashMap<>();
        Map<String, String> headers = new HashMap<>();
        if (failure.status() != null) {
            details.put(STATUS, failure.status());
        }
        Duration wait = failure.retryAfter();
        if (wait != null) {
            long seconds = Math.max(1, (wait.toMillis() + 999) / 1_000);
            details.put(RETRY_AFTER_SECONDS, seconds);
            headers.put(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
        }
        AiException.Reason reason = failure.reason();
        return new ApiException(
                statusOf(reason), codeOf(reason), failure.getMessage(), details, headers);
    }

    /** The answer of the API while the AI features are off. */
    public static ApiException disabled() {
        return new ApiException(
                HttpStatus.CONFLICT,
                DISABLED,
                "The AI features are off. POSTFLY_AI_ENABLED turns them on.");
    }
}
