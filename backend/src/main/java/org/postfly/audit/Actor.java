package org.postfly.audit;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Who did something that the audit log notes.
 *
 * @param id the id of the user or of the key, or {@code null} for Postfly itself, and for a sign-in
 *     that failed for an address that no account has
 * @param label the email address of a user or the prefix of a key, which are no secrets, or {@code
 *     null} where there is no id
 */
public record Actor(ActorType type, @Nullable UUID id, @Nullable String label) {

    /** Postfly itself. */
    public static final Actor SYSTEM = new Actor(ActorType.SYSTEM, null, null);

    /** Someone who tried to sign in with an address that no account has. It is not kept. */
    public static final Actor UNKNOWN_USER = new Actor(ActorType.USER, null, null);

    public static Actor user(UUID id, String email) {
        return new Actor(ActorType.USER, id, email);
    }

    public static Actor apiKey(UUID id, String prefix) {
        return new Actor(ActorType.API_KEY, id, prefix);
    }

    /** An agent that uses the MCP server, by the key that it sent. */
    public static Actor mcp(UUID id, String prefix) {
        return new Actor(ActorType.MCP, id, prefix);
    }
}
