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
    default AiAnswer generate(AiFeature feature, AiPrompt prompt, AnswerSchema schema) {
        return generate(feature, prompt, schema, AnswerCheck.NONE);
    }

    /**
     * Sends the prompt, and answers what the model answered, held to the schema and to the check.
     * An answer that does not fit the schema is asked for once more with the same prompt, and one
     * that fails the check with the prompt that the check makes. Either way, there are at most two
     * requests.
     *
     * @throws AiException if the model gave no answer that can be used
     */
    AiAnswer generate(AiFeature feature, AiPrompt prompt, AnswerSchema schema, AnswerCheck check);
}
