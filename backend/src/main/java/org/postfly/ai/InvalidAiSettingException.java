package org.postfly.ai;

/**
 * A setting of the AI features that Postfly cannot start with. The message names the setting and
 * says what is wrong with it, and never repeats a base URL, which can have a password in it.
 */
public class InvalidAiSettingException extends RuntimeException {

    public InvalidAiSettingException(String message) {
        super(message);
    }
}
