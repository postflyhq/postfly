package org.postfly.ai;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface AiUsageRepository extends JpaRepository<AiUsage, LocalDate> {

    /** How many requests went to the model on a day, in UTC. */
    default int requestsOn(LocalDate day) {
        return findById(day).map(AiUsage::getRequests).orElse(0);
    }

    /**
     * Counts a request to the model on a day, in UTC, unless the limit went already. It is one
     * statement: instances that ask at the same moment wait for each other at the row of the day,
     * and each one sees what the one before it counted, so that no more than the limit go.
     *
     * @return how many requests went on the day with this one, or nothing if it may not go
     */
    @Transactional
    @Query(
            value =
                    """
                    INSERT INTO ai_usage (day, requests) VALUES (:day, 1)
                    ON CONFLICT (day) DO UPDATE SET requests = ai_usage.requests + 1
                    WHERE ai_usage.requests < :limit
                    RETURNING requests
                    """,
            nativeQuery = true)
    Optional<Integer> reserve(LocalDate day, int limit);
}
