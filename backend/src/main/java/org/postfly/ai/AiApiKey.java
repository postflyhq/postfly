package org.postfly.ai;

import org.jspecify.annotations.Nullable;

/**
 * The key of the provider, {@code POSTFLY_AI_API_KEY}, as it is: it is read without {@code
 * application.yml}, like every secret of the settings, and never shown, logged or stored.
 */
final class AiApiKey {

    /** Longer than any key of a provider, and short enough for a header. */
    static final int MAX_LENGTH = 1_000;

    private AiApiKey() {}

    /**
     * Checks the key.
     *
     * @param value the value of the variable, or {@code null} if it is not set
     * @return the key, or {@code null} if there is none, which the API of OpenAI and a server of
     *     one's own can be without
     * @throws InvalidAiSettingException if the key cannot be sent, or Anthropic is the provider and
     *     there is none. Its message never repeats the key.
     */
    static @Nullable String check(AiProvider provider, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            if (provider == AiProvider.ANTHROPIC) {
                throw new InvalidAiSettingException(
                        "%s is not set. The API of Anthropic takes a key."
                                .formatted(AiSettings.API_KEY));
            }
            return null;
        }
        if (value.length() > MAX_LENGTH || !value.chars().allMatch(c -> c > ' ' && c < 127)) {
            throw new InvalidAiSettingException(
                    "%s must be a key: up to %d letters, digits and signs, without spaces."
                            .formatted(AiSettings.API_KEY, MAX_LENGTH));
        }
        return value;
    }
}
