package org.postfly.ai.explain;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.postfly.common.JsonNodeConverter;
import tools.jackson.databind.JsonNode;

/**
 * The explanation of a failed delivery that a model wrote, kept so that it is not asked for again:
 * the latest one of the delivery, for the number of attempts that it had then. It goes with its
 * delivery.
 *
 * <p>SQL keeps one ({@link DeliveryExplanationRepository#keep}), and nothing else changes a row.
 */
@Entity
@Immutable
@Table(name = "delivery_explanations")
public class DeliveryExplanation {

    @Id private UUID deliveryId;

    private int attemptCount;

    /** What the model answered, as Postfly shows it. */
    @Convert(converter = JsonNodeConverter.class)
    @JdbcTypeCode(SqlTypes.JSON)
    private JsonNode answer;

    /** What went to the model, as the disclosure shows it: a list of the prompts. */
    @Convert(converter = JsonNodeConverter.class)
    @JdbcTypeCode(SqlTypes.JSON)
    private JsonNode sent;

    private String model;

    private long durationMs;

    private int requests;

    private @Nullable Long inputTokens;

    private @Nullable Long outputTokens;

    private Instant createdAt;

    protected DeliveryExplanation() {}

    public DeliveryExplanation(
            UUID deliveryId,
            int attemptCount,
            JsonNode answer,
            JsonNode sent,
            String model,
            long durationMs,
            int requests,
            @Nullable Long inputTokens,
            @Nullable Long outputTokens,
            Instant createdAt) {
        this.deliveryId = deliveryId;
        this.attemptCount = attemptCount;
        this.answer = answer;
        this.sent = sent;
        this.model = model;
        this.durationMs = durationMs;
        this.requests = requests;
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.createdAt = createdAt;
    }

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public JsonNode getAnswer() {
        return answer;
    }

    public JsonNode getSent() {
        return sent;
    }

    public String getModel() {
        return model;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public int getRequests() {
        return requests;
    }

    public @Nullable Long getInputTokens() {
        return inputTokens;
    }

    public @Nullable Long getOutputTokens() {
        return outputTokens;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** Without the answer and what was sent, which can repeat data of webhooks. */
    @Override
    public String toString() {
        return "DeliveryExplanation[deliveryId=%s, attemptCount=%d]"
                .formatted(deliveryId, attemptCount);
    }
}
