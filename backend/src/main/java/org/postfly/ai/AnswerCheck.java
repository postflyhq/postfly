package org.postfly.ai;

import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * What a feature holds an answer to, beyond its schema, such as filter rules that Postfly can use.
 * An answer that fails the check is asked for once more, with a prompt that says what was wrong.
 * The two requests are one question, as two are for an answer that did not fit its schema: at most
 * {@value DefaultAiClient#MOST_REQUESTS} requests, and one note in the audit log.
 */
public interface AnswerCheck {

    /** Finds nothing: every answer that fits its schema can be used. */
    AnswerCheck NONE =
            new AnswerCheck() {
                @Override
                public Optional<String> problemOf(JsonNode answer) {
                    return Optional.empty();
                }

                @Override
                public AiPrompt again(AiPrompt asked, JsonNode answer, String problem) {
                    throw new IllegalStateException(
                            "An answer without a problem is not asked again");
                }
            };

    /**
     * @param answer an answer that fits its schema
     * @return what is wrong with the answer, in Postfly's words, or empty if it can be used
     */
    Optional<String> problemOf(JsonNode answer);

    /**
     * The prompt that asks once more, after an answer with a problem. It has the version of the
     * system prompt of the first one.
     *
     * @param asked the prompt that got the answer
     * @param answer the answer
     * @param problem what {@link #problemOf} found
     */
    AiPrompt again(AiPrompt asked, JsonNode answer, String problem);
}
