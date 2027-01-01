package org.postfly.delivery;

/**
 * What an attempt at a destination that acknowledges later carries for the acknowledgement.
 *
 * @param url where the destination sends it: {@code {POSTFLY_PUBLIC_URL}/ack/{deliveryId}}
 * @param token the token of the attempt, which the acknowledgement brings back. {@link
 *     AckToken#toString()} does not show it.
 */
record Ack(String url, AckToken token) {}
