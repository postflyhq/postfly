package org.postfly.mcp;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.destinations.Destination;

/**
 * A destination as the tools that change one answer it: without its headers and its signing secret,
 * which are set in the web UI alone.
 */
final class DestinationRows {

    private DestinationRows() {}

    /**
     * @param timeoutMs how long an attempt may take, in milliseconds
     * @param maxConcurrency how many deliveries may be under way to it at once
     * @param rateLimitPerMinute how many deliveries it may get in a minute, from each instance, or
     *     {@code null} for no limit
     */
    record DestinationResult(
            UUID id,
            String name,
            String url,
            int timeoutMs,
            int maxConcurrency,
            @Nullable Integer rateLimitPerMinute,
            boolean asyncAck,
            int ackTimeoutSeconds,
            boolean paused) {}

    static DestinationResult resultOf(Destination destination) {
        return new DestinationResult(
                destination.getId(),
                destination.getName(),
                destination.getUrl(),
                destination.getTimeoutMs(),
                destination.getMaxConcurrency(),
                destination.getRateLimitPerMinute(),
                destination.isAsyncAck(),
                destination.getAckTimeoutSeconds(),
                destination.isPaused());
    }
}
