package org.postfly.ai.redact;

import java.util.List;

/**
 * What goes to a model of the bodies of webhooks: their shape alone, or their values with what
 * looks like personal data or a secret masked.
 *
 * @param includeValues whether values go too, masked. Without them, a body goes as its shape: the
 *     paths of its JSON with the types of their values.
 * @param paths the places whose values never go, whatever else the value is
 */
public record Redaction(boolean includeValues, List<RedactPath> paths) {

    public Redaction {
        paths = List.copyOf(paths);
    }

    /** The shape of a body, and none of its values. */
    public static Redaction shapeOnly() {
        return new Redaction(false, List.of());
    }
}
