package org.postfly.ai.redact;

import java.util.ArrayList;
import java.util.List;

/**
 * A place in the JSON of a body whose value never goes to a model: {@code $}, then any number of
 * {@code .name}, {@code ['name']}, {@code ["name"]}, {@code [0]} and {@code [*]}, which is every
 * entry of a list. What is below the place goes with it.
 *
 * @param text the path as it was written
 * @param steps the names and positions, from the top
 */
public record RedactPath(String text, List<Step> steps) {

    /** The longest path that Postfly takes, as a filter rule takes one. */
    static final int MAX_LENGTH = 500;

    /** One step from a value into the one inside it. */
    public sealed interface Step permits Name, Position, Every {}

    /** A property of an object. */
    public record Name(String name) implements Step {}

    /** An entry of a list, counted from 0. */
    public record Position(int index) implements Step {}

    /** Every entry of a list. */
    public record Every() implements Step {}

    /**
     * Reads paths with commas between them, such as {@code $.customer.email, $.items[*].address}.
     * Nothing, or only spaces, is no path.
     *
     * @throws IllegalArgumentException with a message for the admin, which names the path that
     *     cannot be read by its place in the list and does not repeat it
     */
    public static List<RedactPath> parseAll(String text) {
        List<RedactPath> paths = new ArrayList<>();
        Reader reader = new Reader(text);
        reader.skipSpaces();
        while (!reader.atEnd()) {
            int start = reader.position;
            List<Step> steps = reader.path(paths.size() + 1);
            paths.add(new RedactPath(text.substring(start, reader.position), List.copyOf(steps)));
            reader.skipSpaces();
            if (!reader.atEnd()) {
                reader.expect(',', paths.size());
                reader.skipSpaces();
                if (reader.atEnd()) {
                    throw new IllegalArgumentException(
                            "The list ends with a comma, and a path is missing after it.");
                }
            }
        }
        return List.copyOf(paths);
    }

    /** Whether the value at this place of a body is the one that the path names. */
    boolean matches(List<Step> place) {
        if (place.size() != steps.size()) {
            return false;
        }
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            Step at = place.get(i);
            boolean same = step instanceof Every ? at instanceof Position : step.equals(at);
            if (!same) {
                return false;
            }
        }
        return true;
    }

    private static final class Reader {

        private final String text;
        private int position;

        Reader(String text) {
            this.text = text;
        }

        boolean atEnd() {
            return position >= text.length();
        }

        void skipSpaces() {
            while (!atEnd() && Character.isWhitespace(text.charAt(position))) {
                position++;
            }
        }

        List<Step> path(int number) {
            int start = position;
            expect('$', number);
            List<Step> steps = new ArrayList<>();
            while (!atEnd() && (peek() == '.' || peek() == '[')) {
                steps.add(peek() == '.' ? name(number) : bracket(number));
            }
            if (position - start > MAX_LENGTH) {
                throw new IllegalArgumentException(
                        "Path %d of the list is longer than %d characters."
                                .formatted(number, MAX_LENGTH));
            }
            if (!atEnd() && !Character.isWhitespace(peek()) && peek() != ',') {
                throw unreadable(number);
            }
            return steps;
        }

        private Step name(int number) {
            position++;
            int start = position;
            while (!atEnd() && isNamePart(peek(), position == start)) {
                position++;
            }
            if (position == start) {
                throw unreadable(number);
            }
            return new Name(text.substring(start, position));
        }

        private Step bracket(int number) {
            position++;
            if (atEnd()) {
                throw unreadable(number);
            }
            char first = peek();
            Step step;
            if (first == '*') {
                position++;
                step = new Every();
            } else if (first == '\'' || first == '"') {
                step = new Name(quoted(first, number));
            } else if (Character.isDigit(first)) {
                int start = position;
                while (!atEnd() && Character.isDigit(peek())) {
                    position++;
                }
                try {
                    step = new Position(Integer.parseInt(text.substring(start, position)));
                } catch (NumberFormatException e) {
                    throw unreadable(number);
                }
            } else {
                throw unreadable(number);
            }
            expect(']', number);
            return step;
        }

        private String quoted(char quote, int number) {
            position++;
            StringBuilder name = new StringBuilder();
            while (!atEnd() && peek() != quote) {
                char c = text.charAt(position++);
                if (c == '\\') {
                    if (atEnd()) {
                        throw unreadable(number);
                    }
                    c = text.charAt(position++);
                }
                name.append(c);
            }
            expect(quote, number);
            return name.toString();
        }

        private static boolean isNamePart(char c, boolean first) {
            return Character.isLetter(c)
                    || c == '_'
                    || !first && (Character.isDigit(c) || c == '-');
        }

        private char peek() {
            return text.charAt(position);
        }

        void expect(char c, int number) {
            if (atEnd() || peek() != c) {
                throw unreadable(number);
            }
            position++;
        }

        private static IllegalArgumentException unreadable(int number) {
            return new IllegalArgumentException(
                    ("Path %d of the list cannot be read. A path is $ and then names and"
                                    + " positions, such as $.customer.email or"
                                    + " $.items[*].address, with commas between the paths.")
                            .formatted(number));
        }
    }
}
