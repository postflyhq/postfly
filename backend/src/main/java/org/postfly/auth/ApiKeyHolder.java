package org.postfly.auth;

import java.util.Set;
import java.util.UUID;
import org.postfly.audit.Acting;
import org.postfly.audit.Actor;

/**
 * The program that a request comes from, known by the API key that it sent. It is to a request with
 * a key what {@link SignedIn} is to a request of a browser.
 *
 * @param keyId the id of the key
 * @param name what the key is called
 * @param prefix the first characters of the key, which are no secret
 * @param scopes what the key may do
 */
public record ApiKeyHolder(UUID keyId, String name, String prefix, Set<ApiKeyScope> scopes)
        implements Acting {

    public ApiKeyHolder {
        scopes = Set.copyOf(scopes);
    }

    /** The key by its prefix, which is no secret. */
    @Override
    public Actor actor() {
        return Actor.apiKey(keyId, prefix);
    }

    /** Whether the key may do what takes this scope. */
    public boolean may(ApiKeyScope scope) {
        return scopes.contains(scope);
    }
}
