package org.postfly.delivery;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * The token with which a destination that acknowledges later proves that the acknowledgement of a
 * delivery comes from it: 32 random bytes, new for every attempt, sent in {@code
 * Postfly-Ack-Token}. Postfly keeps only its SHA-256 ({@link #hash}), so what the database holds
 * acknowledges nothing.
 *
 * <p>{@link #toString()} does not show the token, so that it never ends up in the log.
 */
final class AckToken {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final String value;

    private AckToken(String value) {
        this.value = value;
    }

    /** A new token, for one attempt. */
    static AckToken create() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return new AckToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    }

    /** The token as it is sent, 43 characters of Base64url. */
    String value() {
        return value;
    }

    /** The SHA-256 of the token, which is what Postfly keeps. */
    byte[] hash() {
        return hash(value);
    }

    /** The SHA-256 of a token as it was sent back. */
    static byte[] hash(String token) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java runtime has SHA-256", e);
        }
    }

    @Override
    public String toString() {
        return "AckToken[hidden]";
    }
}
