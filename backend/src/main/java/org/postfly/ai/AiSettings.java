package org.postfly.ai;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.postfly.ai.redact.RedactPath;
import org.postfly.ai.redact.Redaction;

/**
 * The settings of the AI features, as the variables {@code POSTFLY_AI_*} give them. The features
 * are off unless {@value #ENABLED} is {@code true}, and then Postfly reads the others. With them
 * off, it reads none of the others, and nothing of the features starts.
 *
 * @param enabled whether the AI features are on
 * @param provider whom they ask, or {@code null} while they are off
 * @param baseUrl where the requests go, without a slash at its end, or {@code null} while they are
 *     off
 * @param model the name of the model, or {@code null} while they are off
 * @param timeout how long a request to the model may take
 * @param dailyLimit how many requests may go to the model on a day, in UTC, at all instances
 * @param redaction what goes to the model of the bodies of webhooks
 */
public record AiSettings(
        boolean enabled,
        @Nullable AiProvider provider,
        @Nullable URI baseUrl,
        @Nullable String model,
        Duration timeout,
        int dailyLimit,
        Redaction redaction) {

    static final String ENABLED = "POSTFLY_AI_ENABLED";
    static final String PROVIDER = "POSTFLY_AI_PROVIDER";
    static final String BASE_URL = "POSTFLY_AI_BASE_URL";
    static final String API_KEY = "POSTFLY_AI_API_KEY";
    static final String MODEL = "POSTFLY_AI_MODEL";
    static final String TIMEOUT_MS = "POSTFLY_AI_TIMEOUT_MS";
    static final String DAILY_REQUEST_LIMIT = "POSTFLY_AI_DAILY_REQUEST_LIMIT";
    static final String INCLUDE_VALUES = "POSTFLY_AI_INCLUDE_VALUES";
    static final String REDACT_PATHS = "POSTFLY_AI_REDACT_PATHS";

    /** A minute, unless the setting says otherwise. */
    static final int DEFAULT_TIMEOUT_MS = 60_000;

    static final int LEAST_TIMEOUT_MS = 1_000;

    /** Ten minutes: a model that takes longer has the wrong size for what it is asked. */
    static final int MOST_TIMEOUT_MS = 600_000;

    static final int DEFAULT_DAILY_LIMIT = 500;

    static final int MOST_DAILY_LIMIT = 1_000_000;

    /** The longest name of a model that Postfly takes. */
    static final int MODEL_MAX_LENGTH = 200;

    /** The settings while the AI features are off. */
    static AiSettings off() {
        return new AiSettings(
                false,
                null,
                null,
                null,
                Duration.ofMillis(DEFAULT_TIMEOUT_MS),
                DEFAULT_DAILY_LIMIT,
                Redaction.shapeOnly());
    }

    /**
     * Reads the settings.
     *
     * @param byVariable the value of each variable, or {@code null} for one that is not set
     * @throws InvalidAiSettingException if a setting cannot be used
     */
    static AiSettings parse(Map<String, @Nullable String> byVariable) {
        if (!bool(ENABLED, byVariable.get(ENABLED), false)) {
            return off();
        }
        String providerText = text(byVariable.get(PROVIDER));
        if (providerText.isEmpty()) {
            throw new InvalidAiSettingException(
                    "%s is not set. It is openai or anthropic.".formatted(PROVIDER));
        }
        AiProvider provider =
                AiProvider.of(providerText.toLowerCase(Locale.ROOT))
                        .orElseThrow(() ->
                                new InvalidAiSettingException(
                                        "%s must be openai or anthropic.".formatted(PROVIDER)));
        String baseUrlText = text(byVariable.get(BASE_URL));
        URI baseUrl = baseUrl(baseUrlText.isEmpty() ? provider.defaultBaseUrl() : baseUrlText);
        String model = text(byVariable.get(MODEL));
        if (model.isEmpty()) {
            throw new InvalidAiSettingException(
                    "%s is not set. It is the name of the model, as the provider names it."
                            .formatted(MODEL));
        }
        if (model.length() > MODEL_MAX_LENGTH || !model.chars().allMatch(c -> c > ' ')) {
            throw new InvalidAiSettingException(
                    "%s must be the name of a model: up to %d characters, without spaces."
                            .formatted(MODEL, MODEL_MAX_LENGTH));
        }
        int timeoutMs =
                number(
                        TIMEOUT_MS,
                        byVariable.get(TIMEOUT_MS),
                        DEFAULT_TIMEOUT_MS,
                        LEAST_TIMEOUT_MS,
                        MOST_TIMEOUT_MS);
        int dailyLimit =
                number(
                        DAILY_REQUEST_LIMIT,
                        byVariable.get(DAILY_REQUEST_LIMIT),
                        DEFAULT_DAILY_LIMIT,
                        1,
                        MOST_DAILY_LIMIT);
        boolean includeValues = bool(INCLUDE_VALUES, byVariable.get(INCLUDE_VALUES), false);
        List<RedactPath> redactPaths;
        try {
            redactPaths = RedactPath.parseAll(text(byVariable.get(REDACT_PATHS)));
        } catch (IllegalArgumentException e) {
            throw new InvalidAiSettingException(
                    "%s cannot be used. %s".formatted(REDACT_PATHS, e.getMessage()));
        }
        return new AiSettings(
                true,
                provider,
                baseUrl,
                model,
                Duration.ofMillis(timeoutMs),
                dailyLimit,
                new Redaction(includeValues, redactPaths));
    }

    /** The host of the base URL, with its port if it names one, or {@code null} while off. */
    public @Nullable String baseUrlHost() {
        if (baseUrl == null) {
            return null;
        }
        return baseUrl.getPort() == -1
                ? baseUrl.getHost()
                : baseUrl.getHost() + ":" + baseUrl.getPort();
    }

    /** Without the path of the base URL, which a gateway can have a token in. */
    @Override
    public String toString() {
        return ("AiSettings[enabled=%s, provider=%s, host=%s, model=%s, timeout=%s,"
                        + " dailyLimit=%d, includeValues=%s, redactPaths=%d]")
                .formatted(
                        enabled,
                        provider,
                        baseUrlHost(),
                        model,
                        timeout,
                        dailyLimit,
                        redaction.includeValues(),
                        redaction.paths().size());
    }

    private static URI baseUrl(String text) {
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException e) {
            throw refused("is not an address that can be read");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw refused("does not start with http:// or https://");
        }
        if (uri.getRawUserInfo() != null) {
            throw refused(
                    "has a user name or a password in it. A key goes into " + API_KEY + " instead");
        }
        if (uri.getHost() == null || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw refused("has no host name and port that can be used");
        }
        if (uri.getRawQuery() != null) {
            throw refused("has a query string, the part from the \"?\" on");
        }
        if (uri.getRawFragment() != null) {
            throw refused("has a fragment, the part from the \"#\" on");
        }
        return URI.create(text.replaceAll("/+$", ""));
    }

    private static InvalidAiSettingException refused(String what) {
        return new InvalidAiSettingException("%s %s.".formatted(BASE_URL, what));
    }

    private static String text(@Nullable String value) {
        return value == null ? "" : value.strip();
    }

    private static boolean bool(String variable, @Nullable String value, boolean otherwise) {
        return switch (text(value).toLowerCase(Locale.ROOT)) {
            case "" -> otherwise;
            case "true" -> true;
            case "false" -> false;
            default ->
                    throw new InvalidAiSettingException(
                            "%s must be true or false.".formatted(variable));
        };
    }

    private static int number(
            String variable, @Nullable String value, int otherwise, int least, int most) {
        String text = text(value);
        if (text.isEmpty()) {
            return otherwise;
        }
        long number;
        try {
            number = Long.parseLong(text);
        } catch (NumberFormatException e) {
            number = Long.MIN_VALUE;
        }
        if (number < least || number > most) {
            throw new InvalidAiSettingException(
                    "%s must be a whole number from %d to %d.".formatted(variable, least, most));
        }
        return (int) number;
    }
}
