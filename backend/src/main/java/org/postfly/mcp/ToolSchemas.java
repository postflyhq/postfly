package org.postfly.mcp;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The parts of the JSON Schemas of the arguments of the tools. An object takes no field that its
 * schema does not name, and each field says what it is for, for a model.
 */
final class ToolSchemas {

    private ToolSchemas() {}

    /** The schema of a tool that takes no arguments. */
    static Map<String, Object> none() {
        return object(new LinkedHashMap<>());
    }

    /**
     * An object with these fields.
     *
     * @param properties the schema of each field, in the order in which a model reads them
     * @param required the fields that a call must give
     */
    static Map<String, Object> object(Map<String, Object> properties, String... required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (required.length > 0) {
            schema.put("required", List.of(required));
        }
        schema.put("additionalProperties", false);
        return schema;
    }

    /** The names of the fields that an object takes. */
    static Set<String> propertiesOf(Map<String, Object> schema) {
        return schema.get("properties") instanceof Map<?, ?> properties
                ? properties.keySet().stream()
                        .map(String::valueOf)
                        .collect(Collectors.toUnmodifiableSet())
                : Set.of();
    }

    /** The fields of an object, in their order. */
    static Map<String, Object> fields(Object... namesAndSchemas) {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (int i = 0; i < namesAndSchemas.length; i += 2) {
            fields.put((String) namesAndSchemas[i], namesAndSchemas[i + 1]);
        }
        return fields;
    }

    static Map<String, Object> id(String description) {
        return Map.of("type", "string", "format", "uuid", "description", description);
    }

    static Map<String, Object> time(String description) {
        return Map.of("type", "string", "format", "date-time", "description", description);
    }

    static Map<String, Object> text(String description, int maxLength) {
        return Map.of("type", "string", "maxLength", maxLength, "description", description);
    }

    static Map<String, Object> truth(String description) {
        return Map.of("type", "boolean", "description", description);
    }

    static Map<String, Object> wholeNumber(String description, int min, int max, int fallback) {
        return Map.of(
                "type", "integer",
                "minimum", min,
                "maximum", max,
                "default", fallback,
                "description", description);
    }

    /** A whole number that has no default: the service decides what a call without it gets. */
    static Map<String, Object> wholeNumber(String description, int min, int max) {
        return Map.of(
                "type", "integer", "minimum", min, "maximum", max, "description", description);
    }

    static Map<String, Object> number(String description, double min, double max) {
        return Map.of("type", "number", "minimum", min, "maximum", max, "description", description);
    }

    /**
     * A list.
     *
     * @param items the schema of each entry
     */
    static Map<String, Object> list(String description, int maxItems, Map<String, Object> items) {
        return Map.of(
                "type", "array", "maxItems", maxItems, "items", items, "description", description);
    }

    /** A JSON object whose fields the service checks, as it checks those of the API. */
    static Map<String, Object> anyObject(String description) {
        return Map.of("type", "object", "description", description);
    }

    static Map<String, Object> oneOf(String description, List<String> values) {
        return Map.of("type", "string", "enum", List.copyOf(values), "description", description);
    }
}
