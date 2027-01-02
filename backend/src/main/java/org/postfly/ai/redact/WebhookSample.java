package org.postfly.ai.redact;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.postfly.common.Header;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a model is given of the recent webhooks of a source together, so that it can suggest filter
 * rules for them: how many there were, the types of event that their verifier names, the names of
 * their headers, what their bodies were, and the paths of their JSON with the types of the values
 * there. Each name, type and path has the number of webhooks that have it.
 *
 * <p>No value goes, unless {@code POSTFLY_AI_INCLUDE_VALUES} is {@code true}: then a few values of
 * each header and each path go too, masked as {@link Redactor} masks them, with the places of
 * {@code POSTFLY_AI_REDACT_PATHS} replaced as a whole. A type of event goes also without values, as
 * the verifier names it, when it is a short name of letters, digits and {@code ._:-}, and masked.
 * The headers that never go to a model ({@link Redactor#isLeftOut}) do not go here either, not even
 * by their names.
 */
public final class WebhookSample {

    /** The most types of event that go. The others are counted. */
    public static final int MAX_EVENT_TYPES = 50;

    /** What a type of event must be like to go: a short name, such as {@code invoice.paid}. */
    static final Pattern EVENT_TYPE = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    /** The most names of headers that go. */
    static final int MAX_HEADERS = 100;

    /** The most paths that go, of all the bodies together. */
    static final int MAX_PATHS = JsonShape.MAX_PATHS;

    /** The most values of a header or a path that go, while values go. */
    static final int MAX_VALUES = 5;

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /** What {@link JsonValues} puts at the end of a list that it cut. */
    private static final Pattern MORE = Pattern.compile("\\[\\d+ more]");

    /** What values go of a header or a path, and how many webhooks have it. */
    private static final class Seen {
        final String name;
        final Set<String> types = new LinkedHashSet<>();
        final Set<JsonNode> values = new LinkedHashSet<>();
        int webhooks;

        Seen(String name) {
            this.name = name;
        }
    }

    private final Redactor redactor;
    private final Collection<String> signatureHeaders;
    private int webhooks;
    private final Map<String, Integer> formats = new LinkedHashMap<>();
    private final Map<String, Integer> eventTypes = new LinkedHashMap<>();
    private int otherEventTypes;
    private final Map<String, Seen> headers = new LinkedHashMap<>();
    private final Map<String, Seen> paths = new LinkedHashMap<>();
    private boolean cut;

    /**
     * @param signatureHeaders the headers in which the source checks its signature
     */
    public WebhookSample(Redactor redactor, Collection<String> signatureHeaders) {
        this.redactor = redactor;
        this.signatureHeaders = List.copyOf(signatureHeaders);
        for (String format : List.of("json", "text", "binary", "empty")) {
            formats.put(format, 0);
        }
    }

    /**
     * One webhook more.
     *
     * @param eventType the type of event that the verifier of the source names, if it names one
     */
    public void add(List<Header> headersOfIt, byte[] body, Optional<String> eventType) {
        webhooks++;
        eventType
                .filter(type -> EVENT_TYPE.matcher(type).matches())
                .map(Masks::mask)
                .ifPresent(this::noteEventType);
        noteHeaders(headersOfIt);
        noteBody(body);
    }

    private void noteEventType(String type) {
        if (eventTypes.containsKey(type) || eventTypes.size() < MAX_EVENT_TYPES) {
            eventTypes.merge(type, 1, Integer::sum);
        } else {
            otherEventTypes++;
        }
    }

    private void noteHeaders(List<Header> headersOfIt) {
        Set<String> counted = new LinkedHashSet<>();
        for (Header header : headersOfIt) {
            if (redactor.isLeftOut(header.name(), signatureHeaders)) {
                continue;
            }
            String key = header.name().toLowerCase(Locale.ROOT);
            Seen seen = headers.get(key);
            if (seen == null) {
                if (headers.size() >= MAX_HEADERS) {
                    continue;
                }
                seen = new Seen(header.name());
                headers.put(key, seen);
            }
            if (counted.add(key)) {
                seen.webhooks++;
            }
            if (redactor.includesValues() && seen.values.size() < MAX_VALUES) {
                seen.values.add(NODES.stringNode(Redactor.text(header.value())));
            }
        }
    }

    private void noteBody(byte[] body) {
        JsonNode json = Redactor.json(body);
        String format =
                body.length == 0
                        ? "empty"
                        : json != null ? "json" : Redactor.textOf(body) != null ? "text" : "binary";
        formats.merge(format, 1, Integer::sum);
        if (json == null) {
            return;
        }
        JsonShape.Shape shape = JsonShape.of(json);
        cut |= shape.cut();
        for (Map.Entry<String, String> path : shape.types().entrySet()) {
            Seen seen = paths.get(path.getKey());
            if (seen == null) {
                if (paths.size() >= MAX_PATHS) {
                    cut = true;
                    continue;
                }
                seen = new Seen(path.getKey());
                paths.put(path.getKey(), seen);
            }
            seen.webhooks++;
            seen.types.addAll(List.of(path.getValue().split(" \\| ")));
        }
        if (redactor.includesValues()) {
            noteValues(JsonValues.of(json, redactor.redactPaths()), "$");
        }
    }

    /** The values of a body as {@link JsonValues} masked them, at the paths of its shape. */
    private void noteValues(JsonNode node, String path) {
        if (node.isObject()) {
            for (Map.Entry<String, JsonNode> property : node.properties()) {
                noteValues(property.getValue(), path + JsonShape.step(property.getKey()));
            }
        } else if (node.isArray()) {
            for (JsonNode entry : node) {
                noteValues(entry, path + "[*]");
            }
        } else if (!isMark(node)) {
            Seen seen = paths.get(path);
            if (seen != null && seen.values.size() < MAX_VALUES) {
                seen.values.add(node);
            }
        }
    }

    /** What {@link JsonValues} puts in the place of what it leaves out: no value of the body. */
    private static boolean isMark(JsonNode node) {
        return node.isString()
                && (node.stringValue().equals(JsonValues.LEFT_OUT)
                        || MORE.matcher(node.stringValue()).matches());
    }

    /** What goes to the model. */
    public ObjectNode toJson() {
        ObjectNode sample = NODES.objectNode();
        sample.put("webhooks", webhooks);
        ArrayNode types = sample.putArray("eventTypes");
        eventTypes.entrySet().stream()
                .sorted(
                        Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                                .thenComparing(Map.Entry.comparingByKey()))
                .forEach(type -> {
                    ObjectNode entry = types.addObject();
                    entry.put("type", type.getKey());
                    entry.put("webhooks", type.getValue());
                });
        if (otherEventTypes > 0) {
            sample.put("webhooksOfOtherEventTypes", otherEventTypes);
        }
        ArrayNode headerNames = sample.putArray("headers");
        for (Seen seen : headers.values()) {
            ObjectNode entry = headerNames.addObject();
            entry.put("name", seen.name);
            entry.put("webhooks", seen.webhooks);
            values(entry, seen);
        }
        ObjectNode bodies = sample.putObject("bodies");
        formats.forEach(bodies::put);
        ArrayNode shape = sample.putArray("paths");
        for (Seen seen : paths.values()) {
            ObjectNode entry = shape.addObject();
            entry.put("path", seen.name);
            entry.put("types", String.join(" | ", seen.types));
            entry.put("webhooks", seen.webhooks);
            values(entry, seen);
        }
        if (cut) {
            sample.put(
                    "note",
                    "Paths after the first %d, and below the level %d, are left out."
                            .formatted(MAX_PATHS, JsonShape.MAX_DEPTH));
        }
        return sample;
    }

    private void values(ObjectNode entry, Seen seen) {
        if (redactor.includesValues()) {
            ArrayNode values = entry.putArray("values");
            seen.values.forEach(values::add);
        }
    }
}
