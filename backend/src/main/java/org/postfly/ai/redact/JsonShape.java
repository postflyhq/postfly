package org.postfly.ai.redact;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * The shape of a JSON document: each of its paths with the type of the values there, and no value.
 * The entries of a list share one path ({@code $.items[*].price}), and a path whose values have
 * different types has them all ({@code number | string}). A list has how many entries it has, in a
 * range: {@code array(2-10)}.
 */
final class JsonShape {

    /** The most paths that a shape has. A body with more has the first of them. */
    static final int MAX_PATHS = 500;

    /** The deepest level that a shape goes to, counted from the top, which is 0. */
    static final int MAX_DEPTH = 32;

    /** What a name is like that a path has as it is. Any other goes in brackets and quotes. */
    private static final Pattern PLAIN_NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_-]*");

    private final Map<String, Set<String>> types = new LinkedHashMap<>();
    private boolean cut;

    private JsonShape() {}

    /**
     * @param types the type of the values at each path, in the order in which the paths first come
     * @param cut whether paths were left out: after the first {@value #MAX_PATHS}, or below the
     *     level {@value #MAX_DEPTH}
     */
    record Shape(Map<String, String> types, boolean cut) {}

    static Shape of(JsonNode document) {
        JsonShape shape = new JsonShape();
        shape.visit(document, "$", 0);
        Map<String, String> joined = new LinkedHashMap<>();
        shape.types.forEach((path, types) -> joined.put(path, String.join(" | ", types)));
        return new Shape(joined, shape.cut);
    }

    private void visit(JsonNode node, String path, int depth) {
        note(path, typeOf(node));
        if (!node.isContainer() || node.isEmpty()) {
            return;
        }
        if (depth >= MAX_DEPTH) {
            cut = true;
            return;
        }
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> property : node.properties()) {
                visit(
                        property.getValue(),
                        path + step(Redactor.name(property.getKey())),
                        depth + 1);
            }
        } else {
            for (JsonNode entry : node.values()) {
                visit(entry, path + "[*]", depth + 1);
            }
        }
    }

    private void note(String path, String type) {
        Set<String> at = types.get(path);
        if (at == null) {
            if (types.size() >= MAX_PATHS) {
                cut = true;
                return;
            }
            at = new LinkedHashSet<>();
            types.put(path, at);
        }
        at.add(type);
    }

    static String typeOf(JsonNode node) {
        if (node.isObject()) {
            return "object";
        }
        if (node.isArray()) {
            return "array(" + bucket(node.size()) + ")";
        }
        if (node.isString()) {
            return "string";
        }
        if (node.isNumber()) {
            return "number";
        }
        if (node.isBoolean()) {
            return "boolean";
        }
        return "null";
    }

    /** How many entries a list has, in a range, so that no count tells anything by itself. */
    static String bucket(int size) {
        if (size <= 1) {
            return Integer.toString(size);
        }
        if (size <= 10) {
            return "2-10";
        }
        if (size <= 100) {
            return "11-100";
        }
        return size <= 1000 ? "101-1000" : "1001+";
    }

    /** The step of a path to the property with this name, as JSONPath writes it. */
    static String step(String name) {
        if (PLAIN_NAME.matcher(name).matches()) {
            return "." + name;
        }
        return "['" + name.replace("\\", "\\\\").replace("'", "\\'") + "']";
    }
}
