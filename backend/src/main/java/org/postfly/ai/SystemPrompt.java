package org.postfly.ai;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;

/**
 * What a model is told about its task, from a file of {@code ai/prompts}: the name has the version
 * of the text, such as {@code test.v1}, and a change of the text is a file of its own.
 *
 * @param name the name of the file, without {@code .md}
 * @param text what the file says
 */
public record SystemPrompt(String name, String text) {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z-]*\\.v[1-9][0-9]*");

    /**
     * Reads {@code ai/prompts/<name>.md}.
     *
     * @throws IllegalArgumentException if no file of that name is there
     */
    public static SystemPrompt load(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("A prompt is named as test.v1");
        }
        ClassPathResource file = new ClassPathResource("ai/prompts/" + name + ".md");
        if (!file.exists()) {
            throw new IllegalArgumentException("There is no prompt " + name);
        }
        try (InputStream in = file.getInputStream()) {
            return new SystemPrompt(
                    name, new String(in.readAllBytes(), StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
