package org.postfly.mcp;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * How many tools an API key may call: {@value #CALLS_A_MINUTE} a minute, so that an agent that runs
 * in a loop does not keep the database busy. A key has a bucket of that many calls, which fills up
 * again at the same pace. A burst of calls takes from it, and a call that finds it empty is
 * refused.
 *
 * <p>The buckets are in the memory of this instance, as the other limits of Postfly are: with
 * several instances, a key can make that many calls at each of them.
 */
@Component
class ToolCallLimit {

    static final int CALLS_A_MINUTE = 120;

    private static final Duration MINUTE = Duration.ofMinutes(1);

    /** The time in which a bucket gets one call back. */
    private static final long NANOS_A_CALL = MINUTE.toNanos() / CALLS_A_MINUTE;

    private final Map<UUID, Bucket> buckets = new ConcurrentHashMap<>();
    private final Clock clock;

    ToolCallLimit(Clock clock) {
        this.clock = clock;
    }

    /**
     * Takes a call from the bucket of a key.
     *
     * @return whether the key may make the call
     */
    boolean take(UUID keyId) {
        Instant now = clock.instant();
        forgetFullBuckets(now);
        boolean[] taken = {false};
        buckets.compute(
                keyId,
                (key, bucket) -> {
                    Bucket filled = bucket == null ? Bucket.full(now) : bucket.filledUp(now);
                    if (filled.calls() >= 1) {
                        taken[0] = true;
                        return filled.minusOne();
                    }
                    return filled;
                });
        return taken[0];
    }

    /** How long until a key may call a tool again, after it was refused. At least a second. */
    Duration untilNext(UUID keyId) {
        Bucket bucket = buckets.get(keyId);
        if (bucket == null) {
            return Duration.ofSeconds(1);
        }
        Bucket now = bucket.filledUp(clock.instant());
        if (now.calls() >= 1) {
            return Duration.ofSeconds(1);
        }
        long nanos = (long) ((1 - now.calls()) * NANOS_A_CALL);
        return Duration.ofSeconds(Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L));
    }

    /** A bucket that was left alone for a minute is full again, as a new one would be. */
    private void forgetFullBuckets(Instant now) {
        buckets.values().removeIf(bucket -> !bucket.at().plus(MINUTE).isAfter(now));
    }

    /**
     * @param calls how many calls the key may still make at once, with the part of the next one
     *     that has come back
     * @param at when the bucket was last filled up
     */
    private record Bucket(double calls, Instant at) {

        static Bucket full(Instant now) {
            return new Bucket(CALLS_A_MINUTE, now);
        }

        Bucket filledUp(Instant now) {
            long nanos = Math.max(0, Duration.between(at, now).toNanos());
            double back = (double) nanos / NANOS_A_CALL;
            return new Bucket(Math.min(CALLS_A_MINUTE, calls + back), now.isAfter(at) ? now : at);
        }

        Bucket minusOne() {
            return new Bucket(calls - 1, at);
        }
    }
}
