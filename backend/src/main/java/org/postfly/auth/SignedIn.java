package org.postfly.auth;

import java.util.UUID;
import org.postfly.audit.Acting;
import org.postfly.audit.Actor;

/**
 * Who a request comes from, once it is known. A controller gets it with
 * {@code @AuthenticationPrincipal}.
 *
 * @param userId the id of the user
 * @param email what the user signs in with
 * @param sessionId the session that the request belongs to
 */
public record SignedIn(UUID userId, String email, UUID sessionId) implements Acting {

    @Override
    public Actor actor() {
        return Actor.user(userId, email);
    }
}
