package org.postfly.audit;

import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.postfly.common.JsonNodeConverter;
import tools.jackson.databind.JsonNode;

/**
 * An entry of the audit log: who did what to which thing, when, and what came of it.
 *
 * <p>Hibernate inserts an entry and never updates it. Retention deletes the old ones.
 */
@Entity
@Immutable
@Table(name = "audit_log")
public class AuditEntry {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private Instant at;

    private String actorType;

    private @Nullable UUID actorId;

    private @Nullable String actorLabel;

    private String action;

    private @Nullable String targetType;

    private @Nullable UUID targetId;

    private String result;

    /** Ids, counts and the names of fields, as a JSON object. Never a body or a secret. */
    @Convert(converter = JsonNodeConverter.class)
    @JdbcTypeCode(SqlTypes.JSON)
    private JsonNode details;

    protected AuditEntry() {}

    /**
     * @param targetId the thing that the action is done to, of the kind that the action names, or
     *     {@code null} if there is none
     * @param details a JSON object
     */
    public AuditEntry(
            Actor actor,
            AuditAction action,
            @Nullable UUID targetId,
            AuditResult result,
            JsonNode details,
            Instant at) {
        if (targetId != null && action.target() == null) {
            throw new IllegalArgumentException(action + " has no target");
        }
        if (!details.isObject()) {
            throw new IllegalArgumentException("The details are a JSON object");
        }
        this.at = at;
        this.actorType = actor.type().value();
        this.actorId = actor.id();
        this.actorLabel = actor.label();
        this.action = action.value();
        TargetType target = action.target();
        this.targetType = target == null ? null : target.value();
        this.targetId = targetId;
        this.result = result.value();
        this.details = details;
    }

    public UUID getId() {
        return id;
    }

    public Instant getAt() {
        return at;
    }

    /** As {@link ActorType#value} names it. */
    public String getActorType() {
        return actorType;
    }

    public @Nullable UUID getActorId() {
        return actorId;
    }

    public @Nullable String getActorLabel() {
        return actorLabel;
    }

    /** As {@link AuditAction#value} names it. */
    public String getAction() {
        return action;
    }

    /** As {@link TargetType#value} names it. */
    public @Nullable String getTargetType() {
        return targetType;
    }

    public @Nullable UUID getTargetId() {
        return targetId;
    }

    /** As {@link AuditResult#value} names it. */
    public String getResult() {
        return result;
    }

    public JsonNode getDetails() {
        return details;
    }
}
