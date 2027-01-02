package org.postfly.ai;

import java.util.Arrays;
import java.util.Optional;

/** Whom the AI features ask, as {@value AiSettings#PROVIDER} names it. */
public enum AiProvider {

    /**
     * The API of OpenAI, or of a server that answers as it does: OpenRouter, and local models
     * through Ollama, vLLM or LM Studio, at their base URL.
     */
    OPENAI("openai", "https://api.openai.com/v1"),

    /** The API of Anthropic. */
    ANTHROPIC("anthropic", "https://api.anthropic.com");

    private final String value;

    private final String defaultBaseUrl;

    AiProvider(String value, String defaultBaseUrl) {
        this.value = value;
        this.defaultBaseUrl = defaultBaseUrl;
    }

    /** The name in the setting, and in the API. */
    public String value() {
        return value;
    }

    /** Where the requests go unless {@value AiSettings#BASE_URL} says otherwise. */
    String defaultBaseUrl() {
        return defaultBaseUrl;
    }

    static Optional<AiProvider> of(String value) {
        return Arrays.stream(values()).filter(p -> p.value.equals(value)).findFirst();
    }
}
