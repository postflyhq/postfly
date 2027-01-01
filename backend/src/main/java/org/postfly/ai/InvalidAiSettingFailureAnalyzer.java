package org.postfly.ai;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/**
 * Turns a setting of the AI features that cannot be used into a short startup message that says how
 * to set them, instead of a stack trace. Registered in {@code META-INF/spring.factories}.
 */
class InvalidAiSettingFailureAnalyzer extends AbstractFailureAnalyzer<InvalidAiSettingException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InvalidAiSettingException cause) {
        String action =
                """
                With %s=true, the AI features need a provider and a model, for example:

                    %s=true
                    %s=openai
                    %s=gpt-6-luna
                    %s=sk-...

                For a local model, set %s to its server, such as http://ollama:11434/v1. \
                Leave %s out, or set it to false, to start without the AI features.\
                """
                        .formatted(
                                AiSettings.ENABLED,
                                AiSettings.ENABLED,
                                AiSettings.PROVIDER,
                                AiSettings.MODEL,
                                AiSettings.API_KEY,
                                AiSettings.BASE_URL,
                                AiSettings.ENABLED);
        return new FailureAnalysis(cause.getMessage(), action, cause);
    }
}
