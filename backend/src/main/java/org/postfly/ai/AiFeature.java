package org.postfly.ai;

/**
 * What asks a model. Each feature has its own limit of requests a minute, and its name in the
 * metrics and in the audit log.
 */
public enum AiFeature {

    /** {@code POST /api/ai/test}, which asks a tiny question to see whether the model answers. */
    TEST("test");

    private final String value;

    AiFeature(String value) {
        this.value = value;
    }

    /** The name in the metrics and in the audit log. */
    public String value() {
        return value;
    }
}
