package org.postfly.audit;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.common.Cursor;
import org.postfly.common.JsonFields;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Notes who did what through the API. A change is noted in the transaction that makes it, where
 * there is one, so that there is no change without its entry and no entry without its change. What
 * is not done is noted on its own, at once.
 *
 * <p>The details have ids, counts and the names of fields. Never a body, a secret, a value that a
 * webhook brought or what someone typed: the audit log is read by whoever may read the API, and
 * kept for a long time.
 */
@Service
public class AuditLog {

    /** The name in the details of the fields that a change named. */
    public static final String FIELDS = "fields";

    /**
     * The name in the details of the event that an entry about one of its deliveries is about too.
     * The page of the event finds the entry by it.
     */
    public static final String EVENT_ID = "eventId";

    /** The names in the details of the scope that a key lacked, and of those that a key got. */
    public static final String SCOPE = "scope";

    public static final String SCOPES = "scopes";

    /** The name in the details of how many things a change made, such as deliveries. */
    public static final String COUNT = "count";

    /** The name in the details of the delivery that retries the one that failed. */
    public static final String RETRY_ID = "retryId";

    /** The names in the details of the ends of a new connection. */
    public static final String SOURCE_ID = "sourceId";

    public static final String DESTINATION_ID = "destinationId";

    /** The names in the details of what a test request came to: whether it worked, its status. */
    public static final String SUCCEEDED = "succeeded";

    public static final String STATUS_CODE = "statusCode";

    /**
     * The names in the details of a call of a tool of the MCP server: the tool, the names of the
     * arguments that it was given (never their values), and how long it took.
     */
    public static final String TOOL = "tool";

    public static final String ARGUMENTS = "arguments";

    public static final String DURATION_MS = "durationMs";

    /** The name in the details of what a tool answered when it did not do what it was asked. */
    public static final String TOOL_ERROR = "toolError";

    /**
     * The names in the details of a question of an AI feature to the model: the feature, the
     * provider and the model of the settings, the version of the system prompt, how many requests
     * went and how many tokens they had, and why there is no answer. Never what was sent or
     * answered.
     */
    public static final String FEATURE = "feature";

    public static final String PROVIDER = "provider";

    public static final String MODEL = "model";

    public static final String PROMPT = "prompt";

    public static final String REQUESTS = "requests";

    public static final String INPUT_TOKENS = "inputTokens";

    public static final String OUTPUT_TOKENS = "outputTokens";

    public static final String AI_ERROR = "aiError";

    private static final JsonMapper JSON = JsonMapper.shared();

    private final AuditEntryRepository entries;
    private final Clock clock;

    AuditLog(AuditEntryRepository entries, Clock clock) {
        this.entries = entries;
        this.clock = clock;
    }

    /**
     * What a page of the audit log is asked for by. A value that is {@code null} does not limit.
     *
     * @param eventId for the entries about this event and about its deliveries
     * @param from for the entries from this moment on
     * @param to for the entries before this moment
     * @param after where the page before ended
     * @param limit how many entries at most
     */
    public record Query(
            @Nullable String actorType,
            @Nullable String action,
            @Nullable String targetType,
            @Nullable UUID targetId,
            @Nullable String result,
            @Nullable UUID eventId,
            @Nullable Instant from,
            @Nullable Instant to,
            @Nullable Cursor after,
            int limit) {}

    /**
     * @param next where the next page starts, or {@code null} if this is the last one
     */
    public record Page(List<AuditEntry> entries, @Nullable Cursor next) {}

    /** The entries that the query asks for, the newest first, and no more than its limit. */
    public Page page(Query query) {
        Cursor after = query.after();
        // One more than asked for, to know whether there is a next page.
        List<AuditEntry> found =
                entries.findPage(
                        query.actorType(),
                        query.action(),
                        query.targetType(),
                        query.targetId(),
                        query.result(),
                        query.eventId(),
                        query.from(),
                        query.to(),
                        after == null ? null : after.time(),
                        after == null ? null : after.id(),
                        query.limit() + 1);
        boolean more = found.size() > query.limit();
        List<AuditEntry> shown = more ? found.subList(0, query.limit()) : found;
        AuditEntry last = shown.isEmpty() ? null : shown.getLast();
        return new Page(
                List.copyOf(shown),
                more && last != null ? new Cursor(last.getAt(), last.getId()) : null);
    }

    /** Whoever sent the request that this thread answers, if Postfly let it in. */
    public static Optional<Actor> knownCaller() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof Acting acting
                ? Optional.of(acting.actor())
                : Optional.empty();
    }

    /** Whoever sent the request that this thread answers, or Postfly itself. */
    public static Actor caller() {
        return knownCaller().orElse(Actor.SYSTEM);
    }

    /**
     * The details of a change: the names of the fields that it named, and not their values, which
     * can be secrets.
     */
    public static Map<String, ?> changed(JsonFields fields) {
        return Map.of(FIELDS, List.copyOf(fields.names()));
    }

    /** That the caller of the request did this. */
    public void ok(AuditAction action, @Nullable UUID targetId) {
        ok(caller(), action, targetId, Map.of());
    }

    /** That the caller of the request did this. */
    public void ok(AuditAction action, @Nullable UUID targetId, Map<String, ?> details) {
        ok(caller(), action, targetId, details);
    }

    /** That someone did this, who is not the caller of the request, such as a new admin. */
    public void ok(
            Actor actor, AuditAction action, @Nullable UUID targetId, Map<String, ?> details) {
        write(actor, action, targetId, AuditResult.OK, details);
    }

    /** That someone may not do this, so that it was not done. */
    public void denied(
            Actor actor, AuditAction action, @Nullable UUID targetId, Map<String, ?> details) {
        write(actor, action, targetId, AuditResult.DENIED, details);
    }

    /** That Postfly failed at what someone asked of it. */
    public void error(
            Actor actor, AuditAction action, @Nullable UUID targetId, Map<String, ?> details) {
        write(actor, action, targetId, AuditResult.ERROR, details);
    }

    private void write(
            Actor actor,
            AuditAction action,
            @Nullable UUID targetId,
            AuditResult result,
            Map<String, ?> details) {
        JsonNode json = JSON.valueToTree(details);
        entries.save(new AuditEntry(actor, action, targetId, result, json, clock.instant()));
    }
}
