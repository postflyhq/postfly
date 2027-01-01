package org.postfly.ai;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import org.postfly.ai.redact.Redactor;
import org.postfly.audit.AuditLog;
import org.postfly.common.RawSettings;
import org.postfly.common.RedactedHeaders;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * What the AI features need, made only while they are on. The model is made here, with every
 * setting that it has: an SDK that is given no base URL or no key would look for them in variables
 * of its own, such as {@code OPENAI_API_KEY}. The SDKs try nothing again by themselves, and report
 * to no registry of observations or metrics.
 */
@Configuration(proxyBeanMethods = false)
@Conditional(AiEnabled.class)
class AiConfig {

    @Bean
    AiClient aiClient(
            AiSettings settings,
            ConfigurableEnvironment environment,
            AiUsageRepository usage,
            AuditLog audit,
            MeterRegistry meters,
            Clock clock) {
        String key =
                AiApiKey.check(
                        settings.provider(), RawSettings.read(environment, AiSettings.API_KEY));
        AiRequests guards =
                new AiRequests(
                        settings,
                        new AiFeatureLimit(clock),
                        usage,
                        new AiMetrics(meters),
                        audit,
                        clock);
        return new DefaultAiClient(
                new ModelCall(chatModel(settings, key)), settings.model(), guards);
    }

    @Bean
    Redactor redactor(AiSettings settings, RedactedHeaders redactedHeaders) {
        return new Redactor(settings.redaction(), redactedHeaders);
    }

    static ChatModel chatModel(AiSettings settings, String key) {
        String baseUrl = settings.baseUrl().toString();
        return switch (settings.provider()) {
            case OPENAI ->
                    OpenAiChatModel.builder()
                            .options(
                                    OpenAiChatOptions.builder()
                                            .baseUrl(baseUrl)
                                            // Empty: no key, and no Authorization header.
                                            .apiKey(key == null ? "" : key)
                                            .model(settings.model())
                                            .timeout(settings.timeout())
                                            .maxRetries(0)
                                            .build())
                            .observationRegistry(ObservationRegistry.NOOP)
                            .build();
            case ANTHROPIC ->
                    AnthropicChatModel.builder()
                            .options(
                                    AnthropicChatOptions.builder()
                                            .baseUrl(baseUrl)
                                            .apiKey(key)
                                            .model(settings.model())
                                            .timeout(settings.timeout())
                                            .maxRetries(0)
                                            .build())
                            .observationRegistry(ObservationRegistry.NOOP)
                            .build();
        };
    }
}
