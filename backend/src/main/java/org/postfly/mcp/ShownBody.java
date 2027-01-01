package org.postfly.mcp;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

/**
 * The body of a webhook as a tool answers it: no more than {@code POSTFLY_MCP_MAX_BODY_BYTES} of
 * its start, as text where it is UTF-8 and in Base64 where it is not.
 *
 * @param encoding {@code text} or {@code base64}
 * @param content the start of the body, in that encoding
 * @param shownBytes how many bytes of the body it has
 * @param truncated whether the body goes on after them
 */
record ShownBody(String encoding, String content, int shownBytes, boolean truncated) {

    static final String TEXT = "text";
    static final String BASE64 = "base64";

    /**
     * @param bytes the whole body, as it was received
     * @param maxBytes how many bytes of it to show at most
     */
    static ShownBody of(byte[] bytes, int maxBytes) {
        int shown = Math.min(bytes.length, maxBytes);
        // Not in the middle of a character. A byte that goes on a character is 10xxxxxx, and a
        // character has up to three of them after its first byte. When the first byte that is left
        // out is one, the character that it is a part of is left out whole.
        int end = shown;
        while (end > 0 && end < bytes.length && end > shown - 3 && isContinuation(bytes[end])) {
            end--;
        }
        if (end < bytes.length && isContinuation(bytes[end])) {
            // No UTF-8 there. The decoder says so.
            end = shown;
        }
        try {
            String text =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes, 0, end))
                            .toString();
            return new ShownBody(TEXT, text, end, end < bytes.length);
        } catch (CharacterCodingException e) {
            return new ShownBody(
                    BASE64,
                    Base64.getEncoder().encodeToString(Arrays.copyOf(bytes, shown)),
                    shown,
                    shown < bytes.length);
        }
    }

    private static boolean isContinuation(byte b) {
        return (b & 0xC0) == 0x80;
    }
}
