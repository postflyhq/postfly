package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postfly.ai.redact.Redactor;
import org.postfly.audit.AuditLog;
import org.postfly.common.RedactedHeaders;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

/** What the AI features make, and only while they are on. */
class AiConfigTests {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withUserConfiguration(AiSettingsConfig.class, AiConfig.class)
                    .withBean(RedactedHeaders.class, () -> RedactedHeaders.parse("Authorization"))
                    // What the guards need, which the context of the application has.
                    .withBean(AiUsageRepository.class, () -> mock(AiUsageRepository.class))
                    .withBean(AuditLog.class, () -> mock(AuditLog.class))
                    .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
                    .withBean(Clock.class, Clock::systemUTC)
                    .withPropertyValues(
                            // What a start finds in application.yml for the settings not given.
                            "postfly.ai.enabled=${POSTFLY_AI_ENABLED:false}",
                            "postfly.ai.timeout-ms=60000",
                            "postfly.ai.daily-request-limit=500",
                            // Stray properties of Spring AI's starters start nothing.
                            "spring.ai.model.chat=openai",
                            "spring.ai.openai.api-key=sk-stray",
                            "spring.ai.openai.chat.options.model=gpt-stray",
                            "spring.ai.anthropic.api-key=sk-ant-stray");

    @ParameterizedTest
    @ValueSource(strings = {"false", "", "FALSE"})
    void featuresThatAreOffMakeNothing(String enabled) {
        runner.withPropertyValues("POSTFLY_AI_ENABLED=" + enabled)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(AiClient.class);
                    assertThat(context).doesNotHaveBean(Redactor.class);
                    assertThat(context).doesNotHaveBean(ChatModel.class);
                    assertThat(aiMeters(context)).isEmpty();
                });
    }

    @Test
    void featuresThatAreOnMakeAClientAndTheRedactorButNoBeanOfAModel() {
        runner.withPropertyValues(
                        "POSTFLY_AI_ENABLED= True ",
                        "postfly.ai.provider=openai",
                        "postfly.ai.base-url=http://127.0.0.1:9/v1",
                        "postfly.ai.model=gpt-test")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(AiClient.class);
                    assertThat(context).hasSingleBean(Redactor.class);
                    assertThat(context).doesNotHaveBean(ChatModel.class);
                    // Every feature and result, from the start.
                    MeterRegistry meters = context.getBean(MeterRegistry.class);
                    assertThat(meters.find("postfly.ai.requests").counters())
                            .hasSize(AiFeature.values().length * AiMetrics.results().size());
                    assertThat(meters.find("postfly.ai.request.duration").timers())
                            .hasSize(AiFeature.values().length);
                });
    }

    /** The metrics of the AI features in the registry of the application. */
    private static List<Meter> aiMeters(ApplicationContext context) {
        return context.getBean(MeterRegistry.class).getMeters().stream()
                .filter(meter -> meter.getId().getName().startsWith("postfly.ai."))
                .toList();
    }

    @Test
    void anthropicWithoutAKeyStopsTheStart() {
        runner.withPropertyValues(
                        "POSTFLY_AI_ENABLED=true",
                        "postfly.ai.provider=anthropic",
                        "postfly.ai.model=claude-test")
                .run(context ->
                        assertThat(context)
                                .getFailure()
                                .rootCause()
                                .isInstanceOf(InvalidAiSettingException.class)
                                .hasMessage(
                                        "POSTFLY_AI_API_KEY is not set. The API of Anthropic"
                                                + " takes a key."));
    }

    @Test
    void keyIsTakenAsItIsAndNeverRepeated() {
        assertThat(AiApiKey.check(AiProvider.OPENAI, null)).isNull();
        assertThat(AiApiKey.check(AiProvider.OPENAI, "")).isNull();
        assertThat(AiApiKey.check(AiProvider.ANTHROPIC, "sk-ant-${x}#1"))
                .isEqualTo("sk-ant-${x}#1");
        for (String key : new String[] {"sk-a b", "sk-a\n", "sk-ä", "k".repeat(1_001)}) {
            assertThatThrownBy(() -> AiApiKey.check(AiProvider.OPENAI, key))
                    .isInstanceOf(InvalidAiSettingException.class)
                    .hasMessage(
                            "POSTFLY_AI_API_KEY must be a key: up to 1000 letters, digits and"
                                    + " signs, without spaces.");
        }
    }
}
