package org.postfly.events;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.postfly.common.Cursor;

/**
 * Where a list of events goes on: after the event that was the last one of the page before. The
 * events are listed by the time they were received, the newest first, as a {@link Cursor} has it.
 *
 * @param receivedAt when the last event of the page before was received
 * @param id the id of that event
 */
public record EventCursor(Instant receivedAt, UUID id) {

    /** The cursor as an answer has it: text that means nothing to who gets it. */
    public String encode() {
        return new Cursor(receivedAt, id).encode();
    }

    /**
     * @param text what a request sent as its cursor
     * @return the cursor, or empty if the text is not one that {@link #encode} gives
     */
    public static Optional<EventCursor> decode(String text) {
        return Cursor.decode(text).map(cursor -> new EventCursor(cursor.time(), cursor.id()));
    }
}
