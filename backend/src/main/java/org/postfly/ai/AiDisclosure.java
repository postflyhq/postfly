package org.postfly.ai;

/**
 * What was sent to the model, as it was sent: the disclosure "What's sent to the model". It is made
 * of the prompt that went, and not built again, so that it cannot show anything else.
 *
 * @param prompt the name of the system prompt, with its version, such as {@code test.v1}
 * @param system the system prompt
 * @param user the message, with the data from outside in its blocks, as the redaction left it
 */
public record AiDisclosure(String prompt, String system, String user) {

    public static AiDisclosure of(AiPrompt sent) {
        return new AiDisclosure(sent.version(), sent.system(), sent.user());
    }

    /** Without the texts, which can have data of webhooks: they never go into the log. */
    @Override
    public String toString() {
        return "AiDisclosure[" + prompt + "]";
    }
}
