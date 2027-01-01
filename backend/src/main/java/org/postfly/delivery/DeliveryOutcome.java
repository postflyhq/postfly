package org.postfly.delivery;

import java.time.Duration;

/** What an attempt means for its delivery. */
public sealed interface DeliveryOutcome {

    /** The destination took the delivery. Nothing more is sent. */
    record Succeeded() implements DeliveryOutcome {}

    /**
     * The attempt failed and the delivery is tried again.
     *
     * @param delay how long to wait before the next attempt
     */
    record Retry(Duration delay) implements DeliveryOutcome {}

    /** The attempt failed and the delivery is not tried again. */
    record Failed() implements DeliveryOutcome {}

    /**
     * The destination took the delivery with 202 and acknowledges it later. What the delivery comes
     * to is decided then.
     *
     * @param ackTimeout how long the destination has for the acknowledgement
     */
    record AwaitingAck(Duration ackTimeout) implements DeliveryOutcome {}
}
