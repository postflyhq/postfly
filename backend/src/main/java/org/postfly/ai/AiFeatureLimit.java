package org.postfly.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How often a feature may ask the model: {@value #REQUESTS_A_MINUTE} times a minute, so that a page
 * or an agent that asks in a loop does not spend the daily limit in a moment. A feature has a
 * bucket of that many requests, which fills up again at the same pace. A burst takes from it, and a
 * request that finds it empty is refused, before it asks anything of the database.
 *
 * <p>The buckets are in the memory of this instance, as the other limits of Postfly are: with
 * several instances, a feature can ask that often at each of them. The daily limit counts for all
 * of them together.
 */
final class AiFeatureLimit {

    static final int REQUESTS_A_MINUTE = 20;

    private static final Duration MINUTE = Duration.ofMinutes(1);

    /** The time in which a bucket gets one request back. */
    private static final long NANOS_A_REQUEST = MINUTE.toNanos() / REQUESTS_A_MINUTE;

    private final Map<AiFeature, Bucket> buckets = new ConcurrentHashMap<>();
    private final Clock clock;

    AiFeatureLimit(Clock clock) {
        this.clock = clock;
    }

    /**
     * Takes a request from the bucket of a feature.
     *
     * @return whether the feature may ask the model
     */
    boolean take(AiFeature feature) {
        Instant now = clock.instant();
        boolean[] taken = {false};
        buckets.compute(
                feature,
                (key, bucket) -> {
                    Bucket filled = bucket == null ? Bucket.full(now) : bucket.filledUp(now);
                    if (filled.requests() >= 1) {
                        taken[0] = true;
                        return filled.minusOne();
                    }
                    return filled;
                });
        return taken[0];
    }

    /** How long until a feature may ask again, after it was refused. At least a second. */
    Duration untilNext(AiFeature feature) {
        Bucket bucket = buckets.get(feature);
        if (bucket == null) {
            return Duration.ofSeconds(1);
        }
        Bucket now = bucket.filledUp(clock.instant());
        if (now.requests() >= 1) {
            return Duration.ofSeconds(1);
        }
        long nanos = (long) ((1 - now.requests()) * NANOS_A_REQUEST);
        return Duration.ofSeconds(Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L));
    }

    /**
     * @param requests how many requests the feature may still make at once, with the part of the
     *     next one that has come back
     * @param at when the bucket was last filled up
     */
    private record Bucket(double requests, Instant at) {

        static Bucket full(Instant now) {
            return new Bucket(REQUESTS_A_MINUTE, now);
        }

        Bucket filledUp(Instant now) {
            long nanos = Math.max(0, Duration.between(at, now).toNanos());
            double back = (double) nanos / NANOS_A_REQUEST;
            return new Bucket(
                    Math.min(REQUESTS_A_MINUTE, requests + back), now.isAfter(at) ? now : at);
        }

        Bucket minusOne() {
            return new Bucket(requests - 1, at);
        }
    }
}
