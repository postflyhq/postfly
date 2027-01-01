package org.postfly.ai;

import io.swagger.v3.oas.annotations.Parameter;
import org.postfly.audit.AuditAction;
import org.postfly.audit.Audited;
import org.postfly.common.JsonFields;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Tests the connection to the model: asks it a tiny question, with no data of a webhook, and
 * answers what came of it. It costs a request, so it takes the scope {@code write}.
 */
@RestController
@RequestMapping("/api/ai")
class AiTestController {

    /** The longest reply that is shown: the model is asked for one word. */
    static final int REPLY_MAX = 100;

    static final SystemPrompt SYSTEM = SystemPrompt.load("test.v1");

    static final String MESSAGE = "Answer with the word pong.";

    static final AnswerSchema SCHEMA =
            AnswerSchema.of(
                    """
                    {"type": "object",
                     "properties": {"ok": {"type": "boolean"}, "reply": {"type": "string"}},
                     "required": ["ok", "reply"],
                     "additionalProperties": false}
                    """);

    private final ObjectProvider<AiClient> client;

    AiTestController(ObjectProvider<AiClient> client) {
        this.client = client;
    }

    @PostMapping("/test")
    @Audited(AuditAction.AI_REQUEST)
    AiTestView testAiConnection(
            @Parameter(hidden = true) @RequestBody(required = false) JsonNode body) {
        JsonFields.takesNone(body, JsonFields.NO_FIELDS_MESSAGE);
        AiClient ai = client.getIfAvailable();
        if (ai == null) {
            throw AiErrors.disabled();
        }
        AiPrompt prompt = AiPrompt.of(SYSTEM, UserContent.builder().text(MESSAGE).build());
        AiAnswer answer;
        try {
            answer = ai.generate(AiFeature.TEST, prompt, SCHEMA);
        } catch (AiException e) {
            throw AiErrors.of(e);
        }
        String reply = answer.value().get("reply").stringValue();
        return new AiTestView(
                answer.model(),
                answer.duration().toMillis(),
                answer.requests(),
                answer.inputTokens(),
                answer.outputTokens(),
                cut(reply),
                AiDisclosure.of(prompt));
    }

    /** At most {@value #REPLY_MAX} characters, and never half a character. */
    private static String cut(String reply) {
        if (reply.length() <= REPLY_MAX) {
            return reply;
        }
        int end = REPLY_MAX;
        if (Character.isHighSurrogate(reply.charAt(end - 1))) {
            end--;
        }
        return reply.substring(0, end);
    }
}
