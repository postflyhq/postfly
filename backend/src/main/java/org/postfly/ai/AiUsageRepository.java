package org.postfly.ai;

import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiUsageRepository extends JpaRepository<AiUsage, LocalDate> {

    /** How many requests went to the model on a day, in UTC. */
    default int requestsOn(LocalDate day) {
        return findById(day).map(AiUsage::getRequests).orElse(0);
    }
}
