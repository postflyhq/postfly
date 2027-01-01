package org.postfly.delivery;

/**
 * Where a delivery is in its life. The names are the values stored in {@code deliveries.state}.
 *
 * <pre>
 * PENDING -> IN_FLIGHT -> SUCCEEDED
 *               |
 *               +-> RETRYING -> IN_FLIGHT -> ...
 *               |
 *               +-> FAILED
 *               |
 *               +-> AWAITING_ACK -> SUCCEEDED, RETRYING or FAILED
 * </pre>
 *
 * <p>Only a destination that acknowledges later ({@code async_ack}) gets to {@link #AWAITING_ACK},
 * by answering 202. Its acknowledgement, or the lack of one by the deadline, ends the attempt.
 */
public enum DeliveryState {
    /** Waiting for its first attempt. */
    PENDING,
    /** A worker has claimed it and is sending it. */
    IN_FLIGHT,
    /**
     * The destination took it with 202, and acknowledges it later with a request of its own. Its
     * attempt ends with the acknowledgement, or when the deadline for it is over.
     */
    AWAITING_ACK,
    /** The last attempt failed and another one is scheduled. */
    RETRYING,
    /** The destination answered with a 2xx status. Final. */
    SUCCEEDED,
    /** It will not be tried again: the error cannot be retried or the attempts ran out. Final. */
    FAILED,
    /** The connection's filter rules did not match the event, so it is never sent. Final. */
    FILTERED
}
