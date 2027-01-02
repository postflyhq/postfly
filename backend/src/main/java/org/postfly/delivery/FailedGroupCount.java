package org.postfly.delivery;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Failed deliveries to a destination whose latest attempts came to the same: one row of {@link
 * DeliveryRepository#countFailedByDestinationAndOutcome}.
 *
 * @param lastStatus the status that their latest attempts got, or {@code null} for none
 * @param lastError the words of what went wrong in their latest attempts, or {@code null}
 * @param firstTriedAt when the first attempt of the first of them was made
 * @param firstFailedAt when the first of them failed
 * @param lastFailedAt when the last of them failed
 */
public record FailedGroupCount(
        UUID destinationId,
        @Nullable Integer lastStatus,
        @Nullable String lastError,
        long count,
        Instant firstTriedAt,
        Instant firstFailedAt,
        Instant lastFailedAt) {}
