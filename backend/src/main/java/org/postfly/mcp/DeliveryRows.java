package org.postfly.mcp;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.common.RedactedHeaders.HeaderView;
import org.postfly.events.EventDeliveries.AttemptView;
import org.postfly.events.EventDeliveries.DeliveryView;

/**
 * A delivery and its attempts as the tools answer them: as the API shows them, but with what a
 * destination answered under {@code untrustedPayload}. That is text from outside Postfly, as a
 * webhook is, and an agent reads it as data.
 */
final class DeliveryRows {

    private DeliveryRows() {}

    /**
     * @param state one of the states of the API, such as {@code FAILED}
     * @param origin why the delivery exists: {@code ingest}, {@code replay} or {@code manual_retry}
     * @param replayOf the id of the delivery that this one repeats, or {@code null}
     * @param ackDeadline until when its destination may acknowledge it, while it awaits that, or
     *     {@code null}
     * @param lastError what went wrong in the latest attempt, in Postfly's words, or {@code null}
     * @param attempts the attempts, the first one first
     */
    record DeliveryRow(
            UUID id,
            UUID connectionId,
            UUID destinationId,
            String state,
            String origin,
            @Nullable UUID replayOf,
            int attemptCount,
            @Nullable Instant nextAttemptAt,
            @Nullable Instant ackDeadline,
            @Nullable Integer lastStatus,
            @Nullable String lastError,
            Instant createdAt,
            Instant updatedAt,
            List<AttemptRow> attempts) {}

    /**
     * @param statusCode the HTTP status of the answer, or {@code null} if there was none
     * @param durationMs how long the attempt took, or {@code null} if no request was sent
     * @param error what went wrong when it was not a plain HTTP status, in Postfly's words
     * @param ackStatus what came of the acknowledgement that the destination was to send after
     *     taking the delivery with 202: {@code succeeded}, {@code failed} or {@code expired}, or
     *     {@code null}
     * @param ackedAt when the acknowledgement came, or when its time ran out, or {@code null}
     * @param untrustedPayload what the destination answered, or {@code null} if it did not answer
     */
    record AttemptRow(
            int attemptNumber,
            Instant attemptedAt,
            @Nullable Integer statusCode,
            @Nullable Integer durationMs,
            @Nullable String error,
            @Nullable String ackStatus,
            @Nullable Instant ackedAt,
            @Nullable Answered untrustedPayload) {}

    /**
     * What a destination answered.
     *
     * @param responseHeaders the headers of the answer, those that carry a secret without their
     *     values
     * @param responseSnippet the start of the body of the answer, or {@code null}
     * @param ackMessage what its acknowledgement said, later, or {@code null}
     */
    record Answered(
            List<HeaderView> responseHeaders,
            @Nullable String responseSnippet,
            @Nullable String ackMessage) {}

    static DeliveryRow rowOf(DeliveryView delivery) {
        return new DeliveryRow(
                delivery.id(),
                delivery.connectionId(),
                delivery.destinationId(),
                delivery.state(),
                delivery.origin(),
                delivery.replayOf(),
                delivery.attemptCount(),
                delivery.nextAttemptAt(),
                delivery.ackDeadline(),
                delivery.lastStatus(),
                delivery.lastError(),
                delivery.createdAt(),
                delivery.updatedAt(),
                delivery.attempts().stream().map(DeliveryRows::rowOf).toList());
    }

    static AttemptRow rowOf(AttemptView attempt) {
        boolean answered =
                attempt.responseHeaders() != null
                        || attempt.responseSnippet() != null
                        || attempt.ackMessage() != null;
        return new AttemptRow(
                attempt.attemptNumber(),
                attempt.attemptedAt(),
                attempt.statusCode(),
                attempt.durationMs(),
                attempt.error(),
                attempt.ackStatus(),
                attempt.ackedAt(),
                answered
                        ? new Answered(
                                attempt.responseHeaders() == null
                                        ? List.of()
                                        : attempt.responseHeaders(),
                                attempt.responseSnippet(),
                                attempt.ackMessage())
                        : null);
    }
}
