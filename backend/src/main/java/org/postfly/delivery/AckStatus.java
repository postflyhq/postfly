package org.postfly.delivery;

import java.util.Locale;

/**
 * What the acknowledgement of an attempt said, at a destination that acknowledges later. The names,
 * in lower case, are the values stored in {@code delivery_attempts.ack_status}.
 */
public enum AckStatus {
    /** The destination did the work of the delivery. */
    SUCCEEDED,
    /** The destination could not do it. */
    FAILED,
    /** No acknowledgement came before the deadline, which counts as a timeout. */
    EXPIRED;

    /** The value that is stored and that the API shows. */
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }
}
