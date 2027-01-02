package org.postfly.ai;

/**
 * Asks the model of the settings, for a feature. It is a bean only while the AI features are on. No
 * feature talks to a provider but through this.
 */
public interface AiClient {

    /**
     * Sends the prompt, and answers what the model answered, held to the schema. An answer that
     * cannot be used is asked for once more.
     *
     * @throws AiException if the model gave no answer that can be used
     */
    AiAnswer generate(AiFeature feature, AiPrompt prompt, AnswerSchema schema);
}
