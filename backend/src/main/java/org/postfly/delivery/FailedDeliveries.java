package org.postfly.delivery;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The deliveries that failed and were not sent again, by destination, grouped by why they failed:
 * those that {@code /api/stats} counts, in its order.
 *
 * @param total how many there are
 * @param byDestination the destinations where something failed, the one with the most first
 */
public record FailedDeliveries(long total, List<FailedAtDestination> byDestination) {

    public FailedDeliveries {
        byDestination = List.copyOf(byDestination);
    }

    /**
     * The failed deliveries to one destination.
     *
     * @param count how many there are
     * @param groups how many of them failed in each category and scope, the largest group first
     */
    public record FailedAtDestination(UUID destinationId, long count, List<FailureGroup> groups) {

        public FailedAtDestination {
            groups = List.copyOf(groups);
        }
    }

    /**
     * Failed deliveries to a destination whose latest attempts failed in one category.
     *
     * @param category why their latest attempts failed, one of {@link FailureCategory}
     * @param scope {@code event} if the failures are about these deliveries, and {@code
     *     destination} if everything to the destination failed
     * @param firstFailedAt when the first of them failed
     * @param lastFailedAt when the last of them failed
     */
    public record FailureGroup(
            @Schema(ref = Diagnosis.CATEGORY_SCHEMA) String category,
            @Schema(ref = Diagnosis.SCOPE_SCHEMA) String scope,
            long count,
            Instant firstFailedAt,
            Instant lastFailedAt) {}
}
