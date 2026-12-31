package org.postfly.audit;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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

    private static final JsonMapper JSON = JsonMapper.shared();

    private final AuditEntryRepository entries;
    private final Clock clock;

    AuditLog(AuditEntryRepository entries, Clock clock) {
        this.entries = entries;
        this.clock = clock;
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
