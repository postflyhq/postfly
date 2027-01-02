package org.postfly.audit;

import org.jspecify.annotations.Nullable;

/**
 * What the audit log notes: every request of the API that changes something, and the sign-ins. Each
 * request that changes something names its action on its handler ({@link Audited}).
 */
public enum AuditAction {
    USER_SETUP("user.setup", TargetType.USER),
    USER_SIGN_IN("user.sign_in", TargetType.USER),
    USER_SIGN_OUT("user.sign_out", TargetType.USER),
    API_KEY_CREATE("api_key.create", TargetType.API_KEY),
    API_KEY_REVOKE("api_key.revoke", TargetType.API_KEY),
    SOURCE_CREATE("source.create", TargetType.SOURCE),
    SOURCE_UPDATE("source.update", TargetType.SOURCE),
    SOURCE_ROTATE_SECRET("source.rotate_secret", TargetType.SOURCE),
    SOURCE_DELETE("source.delete", TargetType.SOURCE),
    DESTINATION_CREATE("destination.create", TargetType.DESTINATION),
    DESTINATION_UPDATE("destination.update", TargetType.DESTINATION),
    DESTINATION_PAUSE("destination.pause", TargetType.DESTINATION),
    DESTINATION_RESUME("destination.resume", TargetType.DESTINATION),
    DESTINATION_TEST("destination.test", TargetType.DESTINATION),
    DESTINATION_DELETE("destination.delete", TargetType.DESTINATION),
    CONNECTION_CREATE("connection.create", TargetType.CONNECTION),
    CONNECTION_UPDATE("connection.update", TargetType.CONNECTION),
    CONNECTION_DELETE("connection.delete", TargetType.CONNECTION),
    EVENT_REPLAY("event.replay", TargetType.EVENT),
    DELIVERY_RETRY("delivery.retry", TargetType.DELIVERY),

    /** A retry of the failed deliveries to a destination, which is its target. */
    DELIVERY_BULK_RETRY("delivery.bulk_retry", TargetType.DESTINATION),

    /**
     * A call of a tool of the MCP server. The details name the tool. A tool that changes something
     * notes its change as well, as the request of the API does.
     */
    MCP_TOOL_CALL("mcp.tool_call", null),

    /**
     * A question of an AI feature to the model. The details name the feature, the model and what
     * came of it, and never what was sent or answered.
     */
    AI_REQUEST("ai.request", null),

    /**
     * A request that only reads. It is noted only when it is refused, and the details name its
     * operation.
     */
    READ("read", null);

    private final String value;
    private final @Nullable TargetType target;

    AuditAction(String value, @Nullable TargetType target) {
        this.value = value;
        this.target = target;
    }

    /** The name in the database and in the API. */
    public String value() {
        return value;
    }

    /** What kind of thing the action is done to, by the id in its URL or the one it creates. */
    public @Nullable TargetType target() {
        return target;
    }
}
