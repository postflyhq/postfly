package org.postfly.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.audit.AuditAction;
import org.postfly.audit.AuditLog;
import org.postfly.common.InvalidInputException;
import org.postfly.common.JsonFields;
import org.postfly.common.Names;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Creates, finds and revokes API keys.
 *
 * <p>Nothing about a key is kept in memory: every request with a key asks the database. So a key
 * that is revoked lets nobody in from the next request on, at every instance.
 */
@Service
public class ApiKeys {

    /** The longest name that a key can have, in characters. */
    public static final int NAME_MAX = Names.MAX;

    /** The field of the name, as the API calls it. */
    static final String NAME = "name";

    /** The field of the scopes, as the API calls it. */
    static final String SCOPES = "scopes";

    /** The fields of a new key. */
    static final Set<String> FIELDS = Set.of(NAME, SCOPES);

    /** What a new key may do when its request does not say: look, and change nothing. */
    static final Set<ApiKeyScope> DEFAULT_SCOPES = Set.of(ApiKeyScope.READ);

    static final String EMPTY_LIST_MESSAGE =
            "The value of scopes must name at least one scope. Leave the field out for a key that"
                    + " may only read.";
    static final String NO_SCOPE_MESSAGE =
            "The value of scopes names what is no scope. A scope is one of: %s."
                    .formatted(ApiKeyScope.names());
    static final String TWICE_MESSAGE = "The value of scopes names a scope twice.";

    /**
     * How far the noted time of the last use may fall behind. Noting every use would write to the
     * database for every request of a program.
     */
    static final Duration NOTED_EVERY = Duration.ofMinutes(1);

    private static final Logger log = LoggerFactory.getLogger(ApiKeys.class);

    private final ApiKeyRepository keys;
    private final UserRepository users;
    private final Clock clock;
    private final AuditLog audit;

    ApiKeys(ApiKeyRepository keys, UserRepository users, Clock clock, AuditLog audit) {
        this.keys = keys;
        this.users = users;
        this.clock = clock;
        this.audit = audit;
    }

    /**
     * A key that was just created.
     *
     * @param secret the key itself. It is not stored and cannot be had again.
     */
    public record Created(ApiKey key, String secret) {

        /** Without the key, so that it cannot get into a log by accident. */
        @Override
        public String toString() {
            return "Created[key=%s, secret=(not shown)]".formatted(key.getId());
        }
    }

    /**
     * Creates a key as a request asks for it.
     *
     * @param fields {@code name}, and {@code scopes}, the names of what the key may do. Left out,
     *     the key gets {@link #DEFAULT_SCOPES}.
     * @param createdBy the id of the user who creates it
     * @throws InvalidInputException if a field cannot be used
     */
    @Transactional
    public Created create(JsonFields fields, UUID createdBy) {
        return create(fields.text(NAME), scopesOf(fields), createdBy);
    }

    /**
     * @param name what to call the key
     * @param scopes what the key may do, or {@code null} for {@link #DEFAULT_SCOPES}
     * @param createdBy the id of the user who creates it
     * @throws InvalidInputException if the name cannot be used
     */
    @Transactional
    public Created create(String name, @Nullable Set<ApiKeyScope> scopes, UUID createdBy) {
        String checked = checkName(name);
        Set<ApiKeyScope> may = scopes == null ? DEFAULT_SCOPES : scopes;
        String secret = ApiKeySecret.create();
        // To the microsecond, as the database keeps it: the answer to the request that creates
        // the key then names the same time as every answer after it.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        ApiKey key =
                keys.save(
                        new ApiKey(
                                checked,
                                ApiKeySecret.prefixOf(secret),
                                ApiKeySecret.hash(secret),
                                may,
                                users.getReferenceById(createdBy),
                                now));
        audit.ok(
                AuditAction.API_KEY_CREATE,
                key.getId(),
                Map.of(AuditLog.SCOPES, key.getScopes().stream().map(ApiKeyScope::value).toList()));
        log.info("An API key was created: {} (id {})", key.getPrefix(), key.getId());
        return new Created(key, secret);
    }

    /** Every key, also the revoked ones, the newest first. */
    public List<ApiKey> list() {
        return keys.findAllByOrderByCreatedAtDescIdDesc();
    }

    /**
     * Whose key this is, if it is a key that has not been revoked.
     *
     * @param secret what a request sent as its key. It may be anything.
     */
    public Optional<ApiKeyHolder> find(String secret) {
        if (!ApiKeySecret.hasTheForm(secret)) {
            return Optional.empty();
        }
        ApiKey key = keys.findByKeyHash(ApiKeySecret.hash(secret)).orElse(null);
        if (key == null || key.isRevoked()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Instant lastUsed = key.getLastUsedAt();
        if (lastUsed == null || !now.isBefore(lastUsed.plus(NOTED_EVERY))) {
            keys.noteUse(key.getId(), now);
        }
        return Optional.of(
                new ApiKeyHolder(key.getId(), key.getName(), key.getPrefix(), key.getScopes()));
    }

    /**
     * Revokes the key with this id. Revoking a key twice is fine.
     *
     * @return whether there is such a key
     */
    @Transactional
    public boolean revoke(UUID id) {
        boolean revoked = keys.revoke(id, clock.instant()) == 1;
        if (revoked) {
            log.info("An API key was revoked (id {})", id);
        }
        boolean there = revoked || keys.existsById(id);
        if (there) {
            audit.ok(AuditAction.API_KEY_REVOKE, id);
        }
        return there;
    }

    /**
     * @return the name as it is stored: without the spaces around it
     */
    static String checkName(String name) {
        return Names.checked(NAME, name, "Give the API key a name.");
    }

    /**
     * The scopes that a request names, as a list of their names.
     *
     * @return {@code null} if the request left the field out
     * @throws InvalidInputException if the field is no list of scopes, names none, or names one
     *     twice. A key cannot be without a scope, so {@code null} is refused too.
     */
    static @Nullable Set<ApiKeyScope> scopesOf(JsonFields fields) {
        if (!fields.has(SCOPES)) {
            return null;
        }
        JsonNode names = fields.list(SCOPES);
        if (names == null || names.isEmpty()) {
            throw new InvalidInputException(SCOPES, EMPTY_LIST_MESSAGE);
        }
        Set<ApiKeyScope> scopes = EnumSet.noneOf(ApiKeyScope.class);
        for (JsonNode name : names) {
            ApiKeyScope scope =
                    (name.isString()
                                    ? ApiKeyScope.named(name.stringValue())
                                    : Optional.<ApiKeyScope>empty())
                            .orElseThrow(() -> new InvalidInputException(SCOPES, NO_SCOPE_MESSAGE));
            if (!scopes.add(scope)) {
                throw new InvalidInputException(SCOPES, TWICE_MESSAGE);
            }
        }
        return scopes;
    }
}
