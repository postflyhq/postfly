package org.postfly.ai.explain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface DeliveryExplanationRepository extends JpaRepository<DeliveryExplanation, UUID> {

    /**
     * Keeps the explanation of a delivery in the place of the one that it had, in one statement. A
     * delivery that is gone gets none: the statement reads its row.
     *
     * @param answer what the model answered, as JSON
     * @param sent what went to the model, as JSON
     * @return when it was kept, or nothing if the delivery is gone
     */
    @Transactional
    @Query(
            value =
                    """
                    INSERT INTO delivery_explanations
                      (delivery_id, attempt_count, answer, sent, model, duration_ms, requests,
                       input_tokens, output_tokens, created_at)
                    SELECT id, :attemptCount, CAST(:answer AS jsonb), CAST(:sent AS jsonb), :model,
                           :durationMs, :requests, CAST(:inputTokens AS bigint),
                           CAST(:outputTokens AS bigint), now()
                    FROM deliveries WHERE id = :deliveryId
                    ON CONFLICT (delivery_id) DO UPDATE SET
                      attempt_count = EXCLUDED.attempt_count,
                      answer = EXCLUDED.answer,
                      sent = EXCLUDED.sent,
                      model = EXCLUDED.model,
                      duration_ms = EXCLUDED.duration_ms,
                      requests = EXCLUDED.requests,
                      input_tokens = EXCLUDED.input_tokens,
                      output_tokens = EXCLUDED.output_tokens,
                      created_at = EXCLUDED.created_at
                    RETURNING created_at
                    """,
            nativeQuery = true)
    Optional<Instant> keep(
            UUID deliveryId,
            int attemptCount,
            String answer,
            String sent,
            String model,
            long durationMs,
            int requests,
            @Nullable Long inputTokens,
            @Nullable Long outputTokens);
}
