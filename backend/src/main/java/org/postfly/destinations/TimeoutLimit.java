package org.postfly.destinations;

/**
 * The longest time that an attempt to a destination may be given at this instance, as {@value
 * #VARIABLE} sets it. A destination is not saved with a longer timeout. The claim of a delivery
 * lasts for the timeout of its destination and half a minute more, so a long attempt is not taken
 * back while it is under way.
 *
 * @param maxMs the longest timeout, in milliseconds
 */
public record TimeoutLimit(int maxMs) {

    static final String VARIABLE = "POSTFLY_DELIVERY_MAX_TIMEOUT_MS";

    /** Ten minutes, unless the setting says otherwise. */
    public static final int DEFAULT_MS = 600_000;

    /**
     * The least that the setting can be: the timeout of a destination that is created without one,
     * which has to fit.
     */
    static final int LEAST_MS = 10_000;

    /** The most that the setting can be: an hour. Longer work is acknowledged later. */
    static final int MOST_MS = 3_600_000;

    /**
     * @throws InvalidTimeoutLimitException if the value is not one that the setting can have
     */
    public TimeoutLimit {
        check(maxMs);
    }

    /**
     * The limit as the setting gives it, which can be any whole number.
     *
     * @throws InvalidTimeoutLimitException if the value is not one that the setting can have
     */
    static TimeoutLimit of(long maxMs) {
        check(maxMs);
        return new TimeoutLimit((int) maxMs);
    }

    private static void check(long maxMs) {
        if (maxMs < LEAST_MS || maxMs > MOST_MS) {
            throw new InvalidTimeoutLimitException(
                    "%s must be a whole number from %d to %d. It is %d."
                            .formatted(VARIABLE, LEAST_MS, MOST_MS, maxMs));
        }
    }
}
