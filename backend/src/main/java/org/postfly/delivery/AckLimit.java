package org.postfly.delivery;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.postfly.common.ClientAddress;
import org.springframework.stereotype.Component;

/**
 * How many acknowledgements an address may send: {@value #A_MINUTE} a minute. Anyone can send them,
 * and each one asks the database, so an address that sends more is answered {@code 429} and asks
 * nothing. A token cannot be guessed, so this keeps the database calm and guards nothing else.
 *
 * <p>An address has a bucket of that many acknowledgements, which fills up again at the same pace.
 * An address counts as the limit of the sign-ins counts it ({@link ClientAddress}): one of IPv6 by
 * its network.
 *
 * <p>The buckets are in the memory of this instance, as the other limits of Postfly are. So that
 * many addresses cannot fill the memory, there are at most {@value #MOST_BUCKETS} of them. While
 * they are all taken, the other addresses share one more bucket.
 */
@Component
class AckLimit {

    static final int A_MINUTE = 600;

    static final int MOST_BUCKETS = 10_000;

    private static final Duration MINUTE = Duration.ofMinutes(1);

    /** The time in which a bucket gets one acknowledgement back. */
    private static final long NANOS_AN_ACK = MINUTE.toNanos() / A_MINUTE;

    /** The bucket of the addresses that find no place. No address is named so. */
    private static final String OTHERS = "others";

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final Clock clock;
    private volatile Instant sweptAt = Instant.MIN;

    AckLimit(Clock clock) {
        this.clock = clock;
    }

    /**
     * Takes an acknowledgement from the bucket of an address.
     *
     * @param address the address that the request came from, as {@code getRemoteAddr()} says it
     * @return whether the address may send it
     */
    boolean take(String address) {
        Instant now = clock.instant();
        sweep(now);
        String key = ClientAddress.of(address);
        if (!buckets.containsKey(key) && buckets.size() >= MOST_BUCKETS) {
            key = OTHERS;
        }
        boolean[] taken = {false};
        buckets.compute(
                key,
                (name, bucket) -> {
                    Bucket filled = bucket == null ? Bucket.full(now) : bucket.filledUp(now);
                    if (filled.acks() >= 1) {
                        taken[0] = true;
                        return filled.minusOne();
                    }
                    return filled;
                });
        return taken[0];
    }

    /** How long an address waits for its next acknowledgement, in whole seconds: at least 1. */
    long secondsUntilNext(String address) {
        Bucket bucket = buckets.get(ClientAddress.of(address));
        if (bucket == null) {
            bucket = buckets.get(OTHERS);
        }
        if (bucket == null) {
            return 1;
        }
        Bucket now = bucket.filledUp(clock.instant());
        long nanos = (long) (Math.max(0, 1 - now.acks()) * NANOS_AN_ACK);
        return Math.max(1, (nanos + 999_999_999L) / 1_000_000_000L);
    }

    /**
     * Forgets the buckets that were left alone for a minute: they are full again, as a new one
     * would be. Once a second at most, so that a request does not look at every bucket.
     */
    private void sweep(Instant now) {
        if (now.isBefore(sweptAt.plusSeconds(1))) {
            return;
        }
        sweptAt = now;
        buckets.values().removeIf(bucket -> !bucket.at().plus(MINUTE).isAfter(now));
    }

    /**
     * @param acks how many acknowledgements the address may still send at once, with the part of
     *     the next one that has come back
     * @param at when the bucket was last filled up
     */
    private record Bucket(double acks, Instant at) {

        static Bucket full(Instant now) {
            return new Bucket(A_MINUTE, now);
        }

        Bucket filledUp(Instant now) {
            long nanos = Math.max(0, Duration.between(at, now).toNanos());
            double back = (double) nanos / NANOS_AN_ACK;
            return new Bucket(Math.min(A_MINUTE, acks + back), now.isAfter(at) ? now : at);
        }

        Bucket minusOne() {
            return new Bucket(acks - 1, at);
        }
    }
}
