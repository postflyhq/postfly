package org.postfly.ai;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;

/**
 * One request to the model, through Spring AI's {@link ChatClient}: the system prompt and the
 * message as they are, and the schema as structured output. Nothing here tries again.
 */
final class ModelCall {

    /**
     * What the model answered.
     *
     * @param text the answer as it came, which should be JSON
     * @param model the model that answered, as the provider names it, if it says
     */
    record Reply(
            String text,
            @Nullable String model,
            @Nullable Long inputTokens,
            @Nullable Long outputTokens) {

        @Override
        public String toString() {
            return "Reply[model=%s]".formatted(model);
        }
    }

    private final ChatModel model;
    private final ChatClient chat;

    ModelCall(ChatModel model) {
        this.model = model;
        this.chat = ChatClient.create(model);
    }

    /**
     * @throws AiException if the provider could not be reached or answered with an error
     */
    Reply ask(AiPrompt prompt, AnswerSchema schema) {
        ChatOptions.Builder<?> options = model.getOptions().mutate();
        if (!(options instanceof StructuredOutputChatOptions.Builder<?> structured)) {
            throw new IllegalStateException("The model takes no JSON Schema for its answer");
        }
        structured.outputSchema(schema.json());
        ChatResponse response;
        try {
            // No parameters, so the texts go as they are and are no templates.
            response =
                    chat.prompt()
                            .system(prompt.system())
                            .user(prompt.user())
                            .options(options)
                            .call()
                            .chatResponse();
        } catch (RuntimeException e) {
            throw ModelErrors.of(e);
        }
        if (response == null
                || response.getResult() == null
                || response.getResult().getOutput().getText() == null) {
            throw new AiException(AiException.Reason.INVALID_ANSWER);
        }
        String answeredBy = response.getMetadata().getModel();
        Usage usage = response.getMetadata().getUsage();
        return new Reply(
                response.getResult().getOutput().getText(),
                answeredBy == null || answeredBy.isBlank() ? null : answeredBy,
                tokens(usage == null ? null : usage.getPromptTokens()),
                tokens(usage == null ? null : usage.getCompletionTokens()));
    }

    private static @Nullable Long tokens(@Nullable Integer count) {
        return count == null ? null : count.longValue();
    }
}
