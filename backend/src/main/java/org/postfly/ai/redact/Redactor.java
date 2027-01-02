package org.postfly.ai.redact;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.postfly.common.Header;
import org.postfly.common.RedactedHeaders;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a model is given of a webhook and of the answers of destinations, and nothing else: every
 * part of them that goes to a model goes through here.
 *
 * <p>Whatever the settings are, no header that carries a secret goes ({@link #isLeftOut}), and
 * neither does the path of the request, which is the address of its source, nor its query string. A
 * body goes as its shape, or with its values masked ({@link Redaction}). What a destination
 * answered is always masked, and cut at {@value #SNIPPET_MAX_BYTES} bytes.
 *
 * <p>Nothing here is given a secret of a source or of a destination, or the headers that a
 * destination is sent with.
 */
public final class Redactor {

    /** The most characters of a text that go: of a value, a header and a body that is no JSON. */
    public static final int TEXT_MAX = 200;

    /** The most bytes of what a destination answered that go, in UTF-8. */
    public static final int SNIPPET_MAX_BYTES = 1024;

    /** The most characters of the name of a property that go. */
    static final int NAME_MAX = 100;

    /** What the name of a header has when its value is a secret, whatever the list says. */
    static final List<String> SECRET_WORDS =
            List.of(
                    "auth",
                    "token",
                    "secret",
                    "key",
                    "signature",
                    "password",
                    "cookie",
                    "session",
                    "hmac",
                    "credential");

    private static final String CUT = "…";

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /** Reads a body as the filter rules read it, with numbers as they were written. */
    private static final JsonMapper JSON =
            JsonMapper.builder()
                    .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .enable(DeserializationFeature.USE_BIG_INTEGER_FOR_INTS)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();

    private final Redaction redaction;
    private final RedactedHeaders redactedHeaders;

    /**
     * @param redaction what goes of a body
     * @param redactedHeaders the headers whose values the API does not show, which never go
     */
    public Redactor(Redaction redaction, RedactedHeaders redactedHeaders) {
        this.redaction = redaction;
        this.redactedHeaders = redactedHeaders;
    }

    /** Whether values of bodies and headers of webhooks go, masked, or their shape alone. */
    public boolean includesValues() {
        return redaction.includeValues();
    }

    /** The places of a body whose values are replaced as a whole, while values go. */
    List<RedactPath> redactPaths() {
        return redaction.paths();
    }

    /**
     * A body of a webhook: what it is ({@code format}: {@code json}, {@code text}, {@code binary}
     * or {@code empty}) and how many bytes it has, and then the shape of its JSON ({@code shape}),
     * or its values masked ({@code values}, {@code text}).
     */
    public ObjectNode body(byte[] body) {
        ObjectNode view = NODES.objectNode();
        JsonNode json = json(body);
        String text = json == null ? textOf(body) : null;
        view.put(
                "format",
                body.length == 0
                        ? "empty"
                        : json != null ? "json" : text != null ? "text" : "binary");
        view.put("bytes", body.length);
        if (json != null && redaction.includeValues()) {
            view.set("values", JsonValues.of(json, redaction.paths()));
        } else if (json != null) {
            JsonShape.Shape shape = JsonShape.of(json);
            ObjectNode types = view.putObject("shape");
            shape.types().forEach(types::put);
            if (shape.cut()) {
                view.put(
                        "note",
                        "Paths after the first %d, and below the level %d, are left out."
                                .formatted(JsonShape.MAX_PATHS, JsonShape.MAX_DEPTH));
            }
        } else if (text != null && !text.isEmpty() && redaction.includeValues()) {
            boolean redacted = redaction.paths().stream().anyMatch(path -> path.steps().isEmpty());
            view.put("text", redacted ? JsonValues.REDACTED : text(text));
        }
        return view;
    }

    /**
     * The headers of a webhook, without those that carry a secret: their names alone, in the order
     * in which they came and once each, or with values masked, as {@code {"name", "value"}}.
     *
     * @param signatureHeaders the headers in which the source of the webhook checks its signature
     */
    public ArrayNode requestHeaders(List<Header> headers, Collection<String> signatureHeaders) {
        ArrayNode view = NODES.arrayNode();
        if (redaction.includeValues()) {
            for (Header header : headers) {
                if (!isLeftOut(header.name(), signatureHeaders)) {
                    view.add(header(header));
                }
            }
            return view;
        }
        Set<String> names = new LinkedHashSet<>();
        for (Header header : headers) {
            if (!isLeftOut(header.name(), signatureHeaders)
                    && names.stream().noneMatch(header.name()::equalsIgnoreCase)) {
                names.add(header.name());
            }
        }
        names.forEach(view::add);
        return view;
    }

    /**
     * The headers of what a destination answered, without those that carry a secret, with their
     * values masked, as {@code {"name", "value"}}: the destination is one of the admin's own.
     */
    public ArrayNode responseHeaders(List<Header> headers) {
        ArrayNode view = NODES.arrayNode();
        for (Header header : headers) {
            if (!isLeftOut(header.name(), List.of())) {
                view.add(header(header));
            }
        }
        return view;
    }

    /**
     * The start of what a destination answered: masked, and then cut at {@value #SNIPPET_MAX_BYTES}
     * bytes of UTF-8, with {@code …} at the end if it was cut. Bytes that are no UTF-8 are
     * replaced.
     */
    public String snippet(byte[] snippet) {
        String masked = Masks.mask(new String(snippet, StandardCharsets.UTF_8));
        if (masked.getBytes(StandardCharsets.UTF_8).length <= SNIPPET_MAX_BYTES) {
            return masked;
        }
        int room = SNIPPET_MAX_BYTES - CUT.getBytes(StandardCharsets.UTF_8).length;
        StringBuilder cut = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < masked.length(); ) {
            int codePoint = masked.codePointAt(i);
            String character = Character.toString(codePoint);
            bytes += character.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > room) {
                break;
            }
            cut.append(character);
            i += Character.charCount(codePoint);
        }
        return cut.append(CUT).toString();
    }

    /**
     * Whether a header never goes, with its name and its value: it is on the list of {@code
     * POSTFLY_REDACTED_HEADERS}, the source checks its signature in it, or its name has a word of a
     * secret in it ({@link #SECRET_WORDS}), such as {@code Authorization} and {@code
     * Postfly-Ack-Token}. The list can be set to nothing, and these words still count.
     */
    boolean isLeftOut(String name, Collection<String> signatureHeaders) {
        String lower = name.toLowerCase(Locale.ROOT);
        return redactedHeaders.has(name)
                || signatureHeaders.stream().anyMatch(name::equalsIgnoreCase)
                || SECRET_WORDS.stream().anyMatch(lower::contains);
    }

    /** A text masked, and then cut at {@value #TEXT_MAX} characters, with {@code …} at the end. */
    static String text(String text) {
        return cut(Masks.mask(text), TEXT_MAX);
    }

    /** The name of a property masked, and then cut at {@value #NAME_MAX} characters. */
    static String name(String name) {
        return cut(Masks.mask(name), NAME_MAX);
    }

    private static ObjectNode header(Header header) {
        ObjectNode view = NODES.objectNode();
        view.put("name", header.name());
        view.put("value", text(header.value()));
        return view;
    }

    /**
     * Cut after masking, never before: a secret that is cut can be too short to be found, and its
     * start would go.
     */
    private static String cut(String text, int max) {
        if (text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, max - 1)) + CUT;
    }

    /** The body as JSON, read as the filter rules read it, or {@code null} if it is none. */
    static JsonNode json(byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try {
            JsonNode node = JSON.readTree(body);
            return node == null || node.isMissingNode() ? null : node;
        } catch (JacksonException e) {
            return null;
        }
    }

    /** The body as text, or {@code null} if it is no UTF-8 or has characters of control. */
    static String textOf(byte[] body) {
        String text;
        try {
            text =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(body))
                            .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
        boolean control =
                text.chars().anyMatch(c -> Character.isISOControl(c) && !Character.isWhitespace(c));
        return control ? null : text;
    }
}
