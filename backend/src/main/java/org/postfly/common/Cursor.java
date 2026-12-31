package org.postfly.common;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Where a list goes on whose rows are in the order of a time and an id, the newest first: after the
 * row that was the last one of the page before. Two rows can have the same time, and then the id
 * decides.
 *
 * <p>A cursor names its row by both, and not by the id alone: the row may be deleted by the time
 * the next page is asked for, and the place where it was is still the place to go on from.
 *
 * @param time the time of the last row of the page before
 * @param id the id of that row
 */
public record Cursor(Instant time, UUID id) {

    private static final Pattern ID =
            Pattern.compile(
                    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
                    Pattern.CASE_INSENSITIVE);

    /** The times that PostgreSQL can compare a time with. */
    private static final Instant EARLIEST = Instant.parse("0001-01-01T00:00:00Z");

    private static final Instant LATEST = Instant.parse("9999-12-31T23:59:59.999999999Z");

    private static final String SEPARATOR = ",";

    /** The cursor as an answer has it: text that means nothing to who gets it. */
    public String encode() {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString((time + SEPARATOR + id).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param text what a request sent as its cursor
     * @return the cursor, or empty if the text is not one that {@link #encode} gives
     */
    public static Optional<Cursor> decode(String text) {
        if (text == null) {
            return Optional.empty();
        }
        try {
            String decoded =
                    new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8);
            int separator = decoded.indexOf(SEPARATOR);
            if (separator < 0) {
                return Optional.empty();
            }
            String id = decoded.substring(separator + 1);
            Instant time = Instant.parse(decoded.substring(0, separator));
            if (!ID.matcher(id).matches() || time.isBefore(EARLIEST) || time.isAfter(LATEST)) {
                return Optional.empty();
            }
            return Optional.of(new Cursor(time, UUID.fromString(id)));
        } catch (IllegalArgumentException | DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
