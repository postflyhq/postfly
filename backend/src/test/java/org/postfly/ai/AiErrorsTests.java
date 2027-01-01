package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.postfly.ApiGuide;
import org.postfly.ai.AiException.Reason;
import org.postfly.common.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/**
 * How the API answers a question that got no answer: with the code and the status that the table of
 * errors of the guide has for it. The application of the tests has its AI features off, so this
 * holds the codes that it cannot reach to the table ({@code ApiGuideTests}), and {@link
 * AiTestEndpointTests} reaches them with the features on.
 */
class AiErrorsTests {

    @Test
    void everyReasonHasTheCodeAndTheStatusOfTheGuide() {
        assumeTrue(ApiGuide.read().isPresent(), "docs/api.md is not next to the backend folder");
        Map<String, Integer> inTheGuide = new TreeMap<>();
        ApiGuide.read()
                .orElseThrow()
                .errors()
                .forEach((code, status) -> {
                    if (code.startsWith("ai_")) {
                        inTheGuide.put(code, status);
                    }
                });

        Map<String, Integer> ofTheApi = new TreeMap<>();
        for (Reason reason : Reason.values()) {
            ofTheApi.put(AiErrors.codeOf(reason), AiErrors.statusOf(reason).value());
        }
        ofTheApi.put(AiErrors.DISABLED, AiErrors.disabled().status().value());

        assertThat(inTheGuide).isEqualTo(ofTheApi);
    }

    /** A provider that failed is a server that Postfly asked: no fault of Postfly, no 500. */
    @Test
    void providerThatFailedIsAServerThatFailedAndALimitIsOneToWaitFor() {
        for (Reason reason : Reason.values()) {
            HttpStatus status = AiErrors.statusOf(reason);
            if (reason == Reason.DAILY_LIMIT || reason == Reason.FEATURE_LIMIT) {
                assertThat(status).as(reason.name()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            } else {
                assertThat(status.value()).as(reason.name()).isIn(502, 503, 504);
            }
        }
    }

    @Test
    void answerHasTheWordsOfPostflyTheStatusOfTheProviderAndTheWait() {
        ApiException answer =
                AiErrors.of(new AiException(Reason.RATE_LIMITED, 429, Duration.ofMillis(6_200)));

        assertThat(answer.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(answer.code()).isEqualTo("ai_rate_limited");
        assertThat(answer.getMessage())
                .isEqualTo("The AI provider has too many requests right now.");
        // A part of a second is a second more, so that the next request does not come too early.
        assertThat(answer.details()).isEqualTo(Map.of("status", 429, "retryAfterSeconds", 7L));
        assertThat(answer.headers()).isEqualTo(Map.of(HttpHeaders.RETRY_AFTER, "7"));
    }

    @Test
    void answerWithoutAStatusOrAWaitHasNoDetails() {
        ApiException answer = AiErrors.of(new AiException(Reason.UNREACHABLE));

        assertThat(answer.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(answer.details()).isEmpty();
        assertThat(answer.headers()).isEmpty();
    }
}
