package org.postfly.ai;

import java.util.HashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * The settings of the AI features, which every instance checks when it starts. They are read while
 * the features are off too, but then only whether they are on.
 */
@Configuration(proxyBeanMethods = false)
class AiSettingsConfig {

    /** The property of application.yml that each variable is read through. */
    static final Map<String, String> PROPERTIES =
            Map.of(
                    AiSettings.ENABLED, "postfly.ai.enabled",
                    AiSettings.PROVIDER, "postfly.ai.provider",
                    AiSettings.BASE_URL, "postfly.ai.base-url",
                    AiSettings.MODEL, "postfly.ai.model",
                    AiSettings.TIMEOUT_MS, "postfly.ai.timeout-ms",
                    AiSettings.DAILY_REQUEST_LIMIT, "postfly.ai.daily-request-limit",
                    AiSettings.INCLUDE_VALUES, "postfly.ai.include-values",
                    AiSettings.REDACT_PATHS, "postfly.ai.redact-paths");

    @Bean
    AiSettings aiSettings(Environment environment) {
        Map<String, @Nullable String> byVariable = new HashMap<>();
        PROPERTIES.forEach((variable, property) ->
                byVariable.put(variable, environment.getProperty(property)));
        return AiSettings.parse(byVariable);
    }
}
