package org.postfly.events;

import java.util.List;
import java.util.UUID;
import org.postfly.common.Header;

/**
 * The headers and the body of an event, without the rest of it: what the filter rules of a
 * connection look at.
 *
 * @param headers every request header, in the order and case it was sent
 * @param body the exact bytes that were received. This is the array that was read and not a copy:
 *     treat it as read-only.
 */
public record EventContent(UUID id, List<Header> headers, byte[] body) {

    /** Without the headers and the bytes, which can carry secrets. */
    @Override
    public String toString() {
        return "EventContent[id=%s, bodyBytes=%d]".formatted(id, body.length);
    }
}
