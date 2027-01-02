package org.postfly.delivery;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Deliveries to a destination that failed alike: one row of {@link
 * DeliveryRepository#failingAfter}.
 *
 * @param lastStatus the status that their latest attempts got, or {@code null} for none
 * @param lastError the words of what went wrong in their latest attempts, or {@code null}
 * @param count how many deliveries failed so
 * @param firstFailedAt when the first of their attempts that counted was made
 */
public record FailingGroup(
        @Nullable Integer lastStatus,
        @Nullable String lastError,
        long count,
        Instant firstFailedAt) {}
