package org.postfly.ai;

/**
 * What goes to a model, as it goes: the system prompt and the message. This is also what the
 * disclosure "What's sent to the model" shows, so that it shows what was sent.
 *
 * @param version the name of the system prompt, with its version, such as {@code test.v1}
 * @param system the system prompt
 * @param user the message, with its data from outside in blocks ({@link UserContent})
 */
public record AiPrompt(String version, String system, String user) {

    public static AiPrompt of(SystemPrompt system, String user) {
        return new AiPrompt(system.name(), system.text(), user);
    }

    /** Without the texts, which have data of webhooks: they never go into the log. */
    @Override
    public String toString() {
        return "AiPrompt[" + version + "]";
    }
}
