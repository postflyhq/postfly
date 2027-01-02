package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The category of an attempt, from attempts as Postfly records them: the status of the answer, the
 * words of what went wrong, and what came of the acknowledgement. The words of a failure that the
 * sender itself gives are held to their category in {@link DeliverySenderTests}.
 */
class FailureCategoryTests {

    /** An attempt as it is stored, and the category that it has. */
    private record Recorded(
            @Nullable Integer status,
            @Nullable String error,
            @Nullable String ackStatus,
            FailureCategory category) {}

    private static final List<Recorded> RECORDED =
            List.of(
                    new Recorded(
                            null,
                            "The host name billing.example.test could not be resolved.",
                            null,
                            FailureCategory.DNS_FAILURE),
                    new Recorded(
                            null,
                            "The request failed: Connect to http://127.0.0.1:4919"
                                    + " [/127.0.0.1] failed: Connection refused",
                            null,
                            FailureCategory.CONNECTION_REFUSED),
                    new Recorded(
                            null,
                            "The secure connection (TLS) could not be set up: PKIX path building"
                                    + " failed",
                            null,
                            FailureCategory.TLS_ERROR),
                    new Recorded(
                            null,
                            "The destination did not answer within 10000 ms.",
                            null,
                            FailureCategory.TIMEOUT),
                    new Recorded(408, null, null, FailureCategory.TIMEOUT),
                    new Recorded(
                            null,
                            "10.0.0.5 is a private network address, and"
                                    + " POSTFLY_DESTINATIONS_ALLOW_PRIVATE is false.",
                            null,
                            FailureCategory.SSRF_BLOCKED),
                    new Recorded(
                            null,
                            "metadata.example.test resolves to 169.254.169.254, a link-local"
                                    + " address. Postfly never sends to such addresses.",
                            null,
                            FailureCategory.SSRF_BLOCKED),
                    new Recorded(
                            null,
                            "hooks.example.test is not in POSTFLY_DESTINATIONS_ALLOWLIST.",
                            null,
                            FailureCategory.SSRF_BLOCKED),
                    new Recorded(401, null, null, FailureCategory.AUTH_REJECTED),
                    new Recorded(403, null, null, FailureCategory.AUTH_REJECTED),
                    new Recorded(404, null, null, FailureCategory.NOT_FOUND),
                    new Recorded(400, null, null, FailureCategory.PAYLOAD_REJECTED),
                    new Recorded(413, null, null, FailureCategory.PAYLOAD_REJECTED),
                    new Recorded(422, null, null, FailureCategory.PAYLOAD_REJECTED),
                    new Recorded(429, null, null, FailureCategory.RATE_LIMITED),
                    new Recorded(500, null, null, FailureCategory.SERVER_ERROR),
                    new Recorded(502, null, null, FailureCategory.SERVER_ERROR),
                    new Recorded(503, null, null, FailureCategory.SERVER_ERROR),
                    new Recorded(599, null, null, FailureCategory.SERVER_ERROR),
                    new Recorded(202, null, "failed", FailureCategory.ACK_FAILED),
                    new Recorded(202, null, "expired", FailureCategory.ACK_TIMEOUT),
                    new Recorded(202, AckService.FAILED_ERROR, null, FailureCategory.ACK_FAILED),
                    new Recorded(202, AckService.LATE_ERROR, null, FailureCategory.ACK_TIMEOUT),
                    new Recorded(301, null, null, FailureCategory.UNKNOWN),
                    new Recorded(405, null, null, FailureCategory.UNKNOWN),
                    new Recorded(410, null, null, FailureCategory.UNKNOWN),
                    new Recorded(
                            null,
                            "The request failed: Connection reset",
                            null,
                            FailureCategory.UNKNOWN),
                    new Recorded(
                            null,
                            "The destination's URL must start with http:// or https://.",
                            null,
                            FailureCategory.UNKNOWN),
                    new Recorded(
                            null,
                            DeliveryRepository.ATTEMPT_CUT_OFF,
                            null,
                            FailureCategory.UNKNOWN),
                    new Recorded(null, null, null, FailureCategory.UNKNOWN));

    @Test
    void everyRecordedAttemptHasItsCategory() {
        for (Recorded recorded : RECORDED) {
            assertThat(
                            FailureCategory.of(
                                    recorded.status(), recorded.error(), recorded.ackStatus()))
                    .as("%s", recorded)
                    .contains(recorded.category());
        }
    }

    @Test
    void everyCategoryHasARecordedAttempt() {
        Set<FailureCategory> seen = EnumSet.noneOf(FailureCategory.class);
        RECORDED.forEach(recorded -> seen.add(recorded.category()));

        assertThat(seen).containsExactlyInAnyOrder(FailureCategory.values());
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 201, 202, 204, 299})
    void answerThatTheDestinationTookIsNoFailure(int status) {
        assertThat(FailureCategory.of(status, null, null)).isEmpty();
        assertThat(FailureCategory.of(status, null, "succeeded")).isEmpty();
    }

    @Test
    void takenDeliveryWhoseAcknowledgementHasNotComeIsNoFailure() {
        assertThat(FailureCategory.of(202, null, null)).isEmpty();
    }

    @Test
    void whatCameOfTheAcknowledgementCountsBeforeTheStatusOfTheAnswer() {
        assertThat(FailureCategory.of(200, null, "failed")).contains(FailureCategory.ACK_FAILED);
        assertThat(FailureCategory.of(200, null, "expired")).contains(FailureCategory.ACK_TIMEOUT);
    }

    @Test
    void valuesAreTheNamesInLowerCase() {
        assertThat(Arrays.stream(FailureCategory.values()).map(FailureCategory::value))
                .containsExactly(
                        "dns_failure",
                        "connection_refused",
                        "tls_error",
                        "timeout",
                        "ssrf_blocked",
                        "auth_rejected",
                        "not_found",
                        "payload_rejected",
                        "rate_limited",
                        "server_error",
                        "ack_failed",
                        "ack_timeout",
                        "unknown");
    }

    @Test
    void everyCategoryHasSuggestionsThatAreSentences() {
        for (FailureCategory category : FailureCategory.values()) {
            assertThat(category.suggestions())
                    .as(category.value())
                    .isNotEmpty()
                    .allSatisfy(suggestion ->
                            assertThat(suggestion).matches("[A-Z].*\\.").doesNotContain("  "));
        }
    }

    @Test
    void onlyAPayloadThatWasRefusedAndWorkThatFailedAreAboutTheEventByThemselves() {
        assertThat(Arrays.stream(FailureCategory.values()).filter(FailureCategory::isOfTheEvent))
                .containsExactlyInAnyOrder(
                        FailureCategory.PAYLOAD_REJECTED, FailureCategory.ACK_FAILED);
    }
}
