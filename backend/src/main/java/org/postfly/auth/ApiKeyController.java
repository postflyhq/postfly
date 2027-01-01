package org.postfly.auth;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.audit.AuditAction;
import org.postfly.audit.Audited;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.common.JsonFields;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The API keys of the instance. Only a signed-in user gets here, never a request with an API key
 * (see {@link SecurityConfig}): a key that could create keys would outlive its own revocation.
 */
@RestController
@RequestMapping("/api/api-keys")
class ApiKeyController {

    static final String NO_SUCH_KEY_MESSAGE = "There is no API key with this id.";

    private final ApiKeys keys;

    ApiKeyController(ApiKeys keys) {
        this.keys = keys;
    }

    /**
     * A key as the API shows it: without the key itself, which nobody can have again, and without
     * its hash.
     *
     * @param prefix the first characters of the key, to tell it from the others
     * @param scopes what the key may do
     * @param lastUsedAt when it was last used, to about a minute, or {@code null}
     * @param revokedAt when it was revoked, or {@code null} if it is in use
     */
    record KeyView(
            UUID id,
            String name,
            String prefix,
            @ArraySchema(schema = @Schema(ref = AuthSchemas.SCOPE)) List<String> scopes,
            Instant createdAt,
            @Nullable Instant lastUsedAt,
            @Nullable Instant revokedAt) {

        static KeyView of(ApiKey key) {
            return new KeyView(
                    key.getId(),
                    key.getName(),
                    key.getPrefix(),
                    scopesOf(key),
                    key.getCreatedAt(),
                    key.getLastUsedAt(),
                    key.getRevokedAt());
        }
    }

    /**
     * The answer to the request that creates a key, and the only one that holds the key.
     *
     * @param key the key itself, to send as {@code Authorization: Bearer <key>}
     */
    record CreatedKeyView(
            UUID id,
            String name,
            String prefix,
            @ArraySchema(schema = @Schema(ref = AuthSchemas.SCOPE)) List<String> scopes,
            String key,
            Instant createdAt,
            @Nullable Instant lastUsedAt,
            @Nullable Instant revokedAt) {

        /** Without the key, so that it cannot get into a log by accident. */
        @Override
        public String toString() {
            return "CreatedKeyView[id=%s, name=%s, prefix=%s, scopes=%s, key=(not shown)]"
                    .formatted(id, name, prefix, scopes);
        }
    }

    record KeyList(List<KeyView> items) {}

    /** Every key, also the revoked ones, the newest first. */
    @GetMapping
    KeyList listApiKeys() {
        return new KeyList(keys.list().stream().map(KeyView::of).toList());
    }

    /** Creates a key. The answer shows it, this once. */
    @PostMapping
    @Audited(AuditAction.API_KEY_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(schema = @Schema(ref = AuthSchemas.NEW_KEY)))
    CreatedKeyView createApiKey(
            @RequestBody JsonNode body, @AuthenticationPrincipal SignedIn signedIn) {
        ApiKeys.Created created =
                keys.create(JsonFields.of(body, ApiKeys.FIELDS), signedIn.userId());
        ApiKey key = created.key();
        return new CreatedKeyView(
                key.getId(),
                key.getName(),
                key.getPrefix(),
                scopesOf(key),
                created.secret(),
                key.getCreatedAt(),
                key.getLastUsedAt(),
                key.getRevokedAt());
    }

    /** The names of the scopes of a key, in the order of {@link ApiKeyScope#ALL}. */
    private static List<String> scopesOf(ApiKey key) {
        return ApiKeyScope.ALL.stream()
                .filter(key.getScopes()::contains)
                .map(ApiKeyScope::value)
                .toList();
    }

    /**
     * Revokes a key: it lets nobody in from the next request on. It stays in the list. Revoking a
     * key twice is fine.
     */
    @DeleteMapping("/{id}")
    @Audited(AuditAction.API_KEY_REVOKE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revokeApiKey(@PathVariable UUID id) {
        if (!keys.revoke(id)) {
            throw new ApiException(HttpStatus.NOT_FOUND, ApiError.NOT_FOUND, NO_SUCH_KEY_MESSAGE);
        }
    }
}
