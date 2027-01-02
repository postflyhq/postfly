package org.postfly.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * The rule for the URLs of the API that take a sign-in or a key: a user who is signed in may do
 * everything, and a key what its scopes allow. A request that only reads takes the scope {@code
 * read}, and every other one the scope {@code write}, apart from the requests with {@code POST}
 * that change nothing ({@link #READS_BY_POST}).
 *
 * <p>{@link ApiAccessDocument} goes by the same lists, so that the document says which scope an
 * operation takes, and cannot say another one than this rule asks for.
 */
public final class ApiScopes implements AuthorizationManager<RequestAuthorizationContext> {

    /** The methods that only read, which Spring Security also lets through without a token. */
    static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    /**
     * The requests with {@code POST} that change nothing, and that a key with the scope {@code
     * read} may send, as patterns of their paths. Their handlers name no action for the audit log,
     * as those of the other reads do, but the one that asks the model, which names {@code
     * ai.request}: the explanation of a delivery that fails.
     */
    public static final List<String> READS_BY_POST =
            List.of("/api/connections/test-filter", "/api/deliveries/{id}/explain");

    private static final List<PathPatternRequestMatcher> READ_REQUESTS =
            READS_BY_POST.stream()
                    .map(path -> PathPatternRequestMatcher.pathPattern(HttpMethod.POST, path))
                    .toList();

    private static final List<PathPattern> READ_PATHS =
            READS_BY_POST.stream().map(PathPatternParser.defaultInstance::parse).toList();

    private static final AuthorizationResult LET_IN = new AuthorizationDecision(true);
    private static final AuthorizationResult NOT_SIGNED_IN = new AuthorizationDecision(false);

    private final AuthenticationTrustResolver trust = new AuthenticationTrustResolverImpl();

    ApiScopes() {}

    /**
     * A key that may not do what the request asks for. Spring Security hands it to {@link
     * ApiRefusals} in the exception that turns the request away.
     *
     * @param needed the scope that the request takes
     */
    record MissingScope(ApiKeyScope needed) implements AuthorizationResult {

        @Override
        public boolean isGranted() {
            return false;
        }
    }

    @Override
    public AuthorizationResult authorize(
            Supplier<? extends Authentication> authentication,
            RequestAuthorizationContext context) {
        Authentication who = authentication.get();
        if (who == null || trust.isAnonymous(who) || !who.isAuthenticated()) {
            // Spring Security answers this as a request of nobody: 401.
            return NOT_SIGNED_IN;
        }
        if (has(who, SessionAuthenticationFilter.ROLE)) {
            return LET_IN;
        }
        ApiKeyScope needed = neededBy(context.getRequest());
        return has(who, needed.authority()) ? LET_IN : new MissingScope(needed);
    }

    /** The scope that a request takes. */
    static ApiKeyScope neededBy(HttpServletRequest request) {
        if (READ_METHODS.contains(request.getMethod())) {
            return ApiKeyScope.READ;
        }
        return READ_REQUESTS.stream().anyMatch(read -> read.matches(request))
                ? ApiKeyScope.READ
                : ApiKeyScope.WRITE;
    }

    /**
     * The scope that an operation of the document takes.
     *
     * @param path the path of the operation as the document has it, such as {@code
     *     /api/sources/{id}}
     */
    static ApiKeyScope neededBy(String method, String path) {
        if (READ_METHODS.contains(method)) {
            return ApiKeyScope.READ;
        }
        boolean readByPost =
                method.equals("POST")
                        && READ_PATHS.stream()
                                .anyMatch(read -> read.matches(PathContainer.parsePath(path)));
        return readByPost ? ApiKeyScope.READ : ApiKeyScope.WRITE;
    }

    private static boolean has(Authentication who, String authority) {
        for (GrantedAuthority granted : who.getAuthorities()) {
            if (authority.equals(granted.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
