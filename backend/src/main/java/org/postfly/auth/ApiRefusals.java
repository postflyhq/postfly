package org.postfly.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.postfly.audit.Actor;
import org.postfly.audit.AuditLog;
import org.postfly.audit.AuditedRequests;
import org.postfly.common.ApiError;
import org.postfly.common.ApiErrorWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;

/**
 * How the API says that it does not let a request in: {@code 401} when nobody is signed in, {@code
 * 403} when the request may not do what it asks for. Both are JSON in the form of {@link ApiError},
 * where Spring Security would send a browser to a login page.
 */
@Component
class ApiRefusals implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** Someone is signed in, but may not do this. */
    static final String FORBIDDEN = "forbidden";

    /** The request has an API key that may not do this: it lacks the scope that it takes. */
    static final String INSUFFICIENT_SCOPE = "insufficient_scope";

    static final String UNAUTHENTICATED_MESSAGE = "Sign in to use the API.";
    static final String CSRF_MESSAGE =
            "The request has no valid CSRF token. Send the value of the cookie %s in the header %s."
                    .formatted(SecurityConfig.CSRF_COOKIE, SecurityConfig.CSRF_HEADER);
    static final String FORBIDDEN_MESSAGE = "You are not allowed to do this.";
    static final String FORBIDDEN_WITH_A_KEY_MESSAGE =
            "An API key cannot do this. It takes a user who is signed in.";
    static final String INSUFFICIENT_SCOPE_MESSAGE =
            "This API key may not do this. It takes a key with the scope %s.";

    /** The challenge of a {@code 403} for a key that lacks a scope, as RFC 6750 words it. */
    static final String INSUFFICIENT_SCOPE_CHALLENGE =
            "Bearer error=\"insufficient_scope\", scope=\"%s\"";

    /**
     * How to get in, as every {@code 401} has to say: with a key in the header {@code
     * Authorization}. A browser asks nobody for a password on seeing this scheme.
     */
    static final String CHALLENGE = "Bearer";

    /** The name in the details of the scope that a key lacks. */
    static final String SCOPE = "scope";

    private static final Logger log = LoggerFactory.getLogger(ApiRefusals.class);

    private final ApiErrorWriter errors;
    private final AuditLog audit;
    private final AuditedRequests requests;

    ApiRefusals(ApiErrorWriter errors, AuditLog audit, AuditedRequests requests) {
        this.errors = errors;
        this.audit = audit;
        this.requests = requests;
    }

    /** Nobody is signed in. */
    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException failure)
            throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, CHALLENGE);
        errors.write(
                response,
                HttpStatus.UNAUTHORIZED,
                ApiError.of(ApiError.UNAUTHENTICATED, UNAUTHENTICATED_MESSAGE));
    }

    /**
     * The request may not do this. A key that lacks the scope of the request is told apart from the
     * rest, and so are a missing or wrong CSRF token and a request with an API key that asks for
     * what only a user may do. The audit log notes the refusal when the caller is known.
     */
    @Override
    public void handle(
            HttpServletRequest request, HttpServletResponse response, AccessDeniedException denial)
            throws IOException {
        ApiError error;
        Map<String, Object> details = new LinkedHashMap<>();
        if (denial instanceof AuthorizationDeniedException denied
                && denied.getAuthorizationResult() instanceof ApiScopes.MissingScope missing) {
            String scope = missing.needed().value();
            details.put(AuditLog.SCOPE, scope);
            response.setHeader(
                    HttpHeaders.WWW_AUTHENTICATE, INSUFFICIENT_SCOPE_CHALLENGE.formatted(scope));
            error =
                    ApiError.of(
                            INSUFFICIENT_SCOPE,
                            INSUFFICIENT_SCOPE_MESSAGE.formatted(scope),
                            Map.of(SCOPE, scope));
        } else if (denial instanceof CsrfException) {
            error = ApiError.of(ApiError.CSRF_TOKEN_INVALID, CSRF_MESSAGE);
        } else if (ApiKeyAuthenticationFilter.letInByKey(request)) {
            error = ApiError.of(FORBIDDEN, FORBIDDEN_WITH_A_KEY_MESSAGE);
        } else {
            error = ApiError.of(FORBIDDEN, FORBIDDEN_MESSAGE);
        }
        AuditLog.knownCaller().ifPresent(actor -> note(actor, request, details));
        errors.write(response, HttpStatus.FORBIDDEN, error);
    }

    /**
     * Notes that the caller may not do what the request asks for. A refusal is answered also when
     * the audit log cannot note it.
     */
    private void note(Actor actor, HttpServletRequest request, Map<String, Object> details) {
        try {
            requests.of(request)
                    .ifPresent(asked -> {
                        details.putAll(asked.details());
                        audit.denied(actor, asked.action(), asked.targetId(), details);
                    });
        } catch (RuntimeException e) {
            // Not its words: they can repeat the row, with the address of a user.
            log.warn("The audit log could not note a refusal: {}", e.getClass().getName());
        }
    }
}
