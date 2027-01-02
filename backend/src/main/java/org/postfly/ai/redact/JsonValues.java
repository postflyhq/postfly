package org.postfly.ai.redact;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.postfly.ai.redact.RedactPath.Name;
import org.postfly.ai.redact.RedactPath.Position;
import org.postfly.ai.redact.RedactPath.Step;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A JSON document with its values masked ({@link Masks}), for a model that may have them: a text is
 * cut at {@value Redactor#TEXT_MAX} characters, a list at {@value #MAX_LIST} entries, and the value
 * at a path of {@code POSTFLY_AI_REDACT_PATHS} is replaced as a whole.
 */
final class JsonValues {

    /** The most entries of a list that go. The others are counted. */
    static final int MAX_LIST = 20;

    /** The deepest level that goes, counted from the top, which is 0. */
    static final int MAX_DEPTH = 32;

    /** The most values that go of a document. The others are counted where they are. */
    static final int MAX_VALUES = 2_000;

    static final String REDACTED = "[redacted]";
    static final String LEFT_OUT = "[left out]";

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final List<RedactPath> paths;
    private int values;

    private JsonValues(List<RedactPath> paths) {
        this.paths = paths;
    }

    static JsonNode of(JsonNode document, List<RedactPath> paths) {
        return new JsonValues(paths).visit(document, new ArrayList<>(), 0);
    }

    private JsonNode visit(JsonNode node, List<Step> place, int depth) {
        if (paths.stream().anyMatch(path -> path.matches(place))) {
            return NODES.stringNode(REDACTED);
        }
        values++;
        if (node.isContainer() && !node.isEmpty() && depth >= MAX_DEPTH) {
            return NODES.stringNode(LEFT_OUT);
        }
        if (node.isObject()) {
            ObjectNode object = NODES.objectNode();
            int left = node.size();
            for (Map.Entry<String, JsonNode> property : node.properties()) {
                if (values >= MAX_VALUES) {
                    object.put(unique(object, LEFT_OUT), more(left));
                    break;
                }
                left--;
                place.add(new Name(property.getKey()));
                object.set(
                        unique(object, Redactor.name(property.getKey())),
                        visit(property.getValue(), place, depth + 1));
                place.removeLast();
            }
            return object;
        }
        if (node.isArray()) {
            ArrayNode list = NODES.arrayNode();
            int i = 0;
            for (; i < Math.min(node.size(), MAX_LIST) && values < MAX_VALUES; i++) {
                place.add(new Position(i));
                list.add(visit(node.get(i), place, depth + 1));
                place.removeLast();
            }
            if (i < node.size()) {
                list.add(more(node.size() - i));
            }
            return list;
        }
        if (node.isString()) {
            return NODES.stringNode(Redactor.text(node.stringValue()));
        }
        if (node.isIntegralNumber()
                && Masks.isCardNumber(node.bigIntegerValue().abs().toString())) {
            return NODES.stringNode(Masks.CARD);
        }
        return node;
    }

    private static String more(int count) {
        return "[%d more]".formatted(count);
    }

    /**
     * The name, or the name with a number if the object has it already: two addresses of email as
     * names are both {@code [email]} once they are masked.
     */
    private static String unique(ObjectNode object, String name) {
        String unique = name;
        for (int n = 2; object.has(unique); n++) {
            unique = name + " (" + n + ")";
        }
        return unique;
    }
}
