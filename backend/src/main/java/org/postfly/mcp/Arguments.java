package org.postfly.mcp;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.postfly.common.InvalidInputException;
import org.postfly.common.JsonFields;
import tools.jackson.databind.JsonNode;

/**
 * The arguments of a call of a tool, read as the API reads the parameters of a request: a value
 * that cannot be used is refused as input of its argument, and nothing is turned into another kind.
 * The SDK holds the arguments to the schema of the tool first. This holds them to what the schema
 * cannot say, such as the characters of a text, and to the same rules where a client skips that.
 */
final class Arguments {

    private final JsonFields fields;

    private Arguments(JsonFields fields) {
        this.fields = fields;
    }

    /**
     * @param arguments what the tool was given
     * @param schema the schema of its arguments: the names of its properties are the arguments that
     *     it takes
     * @throws InvalidInputException if the call has an argument that the tool does not take
     */
    static Arguments of(JsonNode arguments, Map<String, Object> schema) {
        Set<String> taken =
                schema.get("properties") instanceof Map<?, ?> properties
                        ? properties.keySet().stream()
                                .map(String::valueOf)
                                .collect(Collectors.toUnmodifiableSet())
                        : Set.of();
        return new Arguments(JsonFields.of(arguments, taken));
    }

    /**
     * @return the id, or {@code null} if the call does not give the argument
     * @throws InvalidInputException if the value is not an id
     */
    @Nullable UUID id(String name) {
        String text = fields.text(name);
        if (text == null) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException(
                    name, "The value of %s must be an id, as the tools give them.".formatted(name));
        }
    }

    /**
     * @throws InvalidInputException if the call does not give the argument, or its value is not an
     *     id
     */
    UUID requiredId(String name) {
        UUID id = id(name);
        if (id == null) {
            throw new InvalidInputException(name, "The tool takes %s.".formatted(name));
        }
        return id;
    }

    /**
     * @param maxLength how many characters the text can have
     * @return the text without the spaces around it, or {@code null} if the call does not give the
     *     argument
     * @throws InvalidInputException if the text is empty or too long, or if it has a NUL character.
     *     PostgreSQL keeps no text with one, and fails when it is asked for one.
     */
    @Nullable String text(String name, int maxLength) {
        String value = fields.text(name);
        if (value == null) {
            return null;
        }
        if (value.indexOf('\u0000') >= 0) {
            throw new InvalidInputException(
                    name, "The value of %s cannot have a NUL character.".formatted(name));
        }
        String text = value.strip();
        if (text.isEmpty()) {
            throw new InvalidInputException(
                    name, "The value of %s cannot be empty.".formatted(name));
        }
        if (text.codePointCount(0, text.length()) > maxLength) {
            throw new InvalidInputException(
                    name,
                    "The value of %s can have up to %d characters.".formatted(name, maxLength));
        }
        return text;
    }

    /**
     * @param fallback the number when the call does not give the argument
     * @throws InvalidInputException if the value is no whole number from {@code min} to {@code max}
     */
    int wholeNumber(String name, int min, int max, int fallback) {
        Integer number = fields.wholeNumber(name, min, max);
        return number == null ? fallback : number;
    }

    /**
     * @return the moment, or {@code null} if the call does not give the argument
     * @throws InvalidInputException if the value is not a time with its time zone
     */
    @Nullable Instant time(String name) {
        return fields.time(name);
    }

    /**
     * @param fallback the value when the call does not give the argument
     * @throws InvalidInputException if the value is not one of these
     */
    @Nullable String oneOf(String name, List<String> values, @Nullable String fallback) {
        String value = fields.text(name);
        if (value == null) {
            return fallback;
        }
        if (!values.contains(value)) {
            throw new InvalidInputException(
                    name,
                    "The value of %s must be one of %s."
                            .formatted(name, String.join(", ", values)));
        }
        return value;
    }

    /**
     * @param fallback the time zone when the call does not give the argument
     * @throws InvalidInputException if the value is not the name of a time zone
     */
    ZoneId timeZone(String name, ZoneId fallback) {
        String value = text(name, 64);
        if (value == null) {
            return fallback;
        }
        try {
            return ZoneId.of(value);
        } catch (DateTimeException e) {
            throw new InvalidInputException(
                    name,
                    "The value of %s must be a time zone, such as Europe/Berlin or UTC."
                            .formatted(name));
        }
    }
}
