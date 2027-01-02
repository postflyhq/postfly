package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.ai.filters.FilterSuggestions;
import org.postfly.ai.redact.Redactor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

/**
 * With the AI features off, as they are unless they are turned on, nothing of them starts: the
 * application of the tests has them off.
 */
@IntegrationTest
class AiDisabledTests {

    /**
     * The packages of Spring AI's models and of the SDKs that they are built on. The transports of
     * the MCP server are of Spring AI too, in {@code org.springframework.ai.mcp}.
     */
    private static final List<String> OF_MODELS =
            List.of(
                    "org.springframework.ai.chat.",
                    "org.springframework.ai.model.",
                    "org.springframework.ai.openai.",
                    "org.springframework.ai.anthropic.",
                    "com.openai.",
                    "com.anthropic.");

    @Autowired private ApplicationContext context;

    @Test
    void noBeanCanAskAModel() {
        List<String> ofModels =
                Arrays.stream(context.getBeanDefinitionNames())
                        .filter(name -> {
                            Class<?> type = context.getType(name);
                            return type != null
                                    && OF_MODELS.stream().anyMatch(type.getName()::startsWith);
                        })
                        .toList();

        assertThat(ofModels).isEmpty();
        assertThat(context.getBeanNamesForType(ChatModel.class)).isEmpty();
        assertThat(context.getBeanNamesForType(AiClient.class)).isEmpty();
        assertThat(context.getBeanNamesForType(Redactor.class)).isEmpty();
        assertThat(context.getBeanNamesForType(FilterSuggestions.class)).isEmpty();
        assertThat(context.getBean(AiSettings.class)).isEqualTo(AiSettings.off());
    }

    /**
     * Nothing can configure a model from stray properties, such as {@code
     * spring.ai.openai.api-key}: no auto-configuration of Spring AI is on the classpath, only its
     * modules.
     */
    @Test
    void noAutoConfigurationOfSpringAiIsThere() throws IOException {
        List<String> configured = new ArrayList<>();
        List<URL> lists =
                Collections.list(
                        getClass()
                                .getClassLoader()
                                .getResources(
                                        "META-INF/spring/org.springframework.boot.autoconfigure"
                                                + ".AutoConfiguration.imports"));
        for (URL list : lists) {
            try (InputStream in = list.openStream()) {
                configured.addAll(
                        new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
            }
        }

        assertThat(lists).isNotEmpty();
        assertThat(configured)
                .isNotEmpty()
                .noneMatch(line -> line.startsWith("org.springframework.ai"));
    }
}
