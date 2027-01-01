package org.postfly.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.server.RequestPath;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

/**
 * What a request of the API asks for, by the handler that it goes to: for the audit log, when the
 * request is not done.
 */
@Component
public class AuditedRequests {

    /** The name in the details of the operation of the request, as the API document names it. */
    public static final String OPERATION = "operation";

    private final ObjectProvider<RequestMappingHandlerMapping> handlers;

    AuditedRequests(
            @Qualifier("requestMappingHandlerMapping")
                    ObjectProvider<RequestMappingHandlerMapping> handlers) {
        this.handlers = handlers;
    }

    /**
     * What a request asked for.
     *
     * @param action the action of its handler, or {@link AuditAction#READ} for one that only reads
     * @param operation the name of its handler, which is the id of its operation in the document
     * @param targetId the id in its URL, if the action has a target and the URL has an id
     */
    public record Request(AuditAction action, String operation, @Nullable UUID targetId) {

        /** The details of an entry about the request. */
        public Map<String, Object> details() {
            return Map.of(OPERATION, operation);
        }
    }

    /**
     * What a request asks for, before its handler is known. This is for a request that is refused
     * on its way to its handler.
     *
     * @return what it asks for, or empty if it goes to no handler of the API
     */
    public Optional<Request> of(HttpServletRequest request) {
        HandlerExecutionChain chain;
        // Outside the dispatcher, the path is not parsed yet. It is parsed for the look, and left
        // as it was.
        RequestPath before =
                ServletRequestPathUtils.hasParsedRequestPath(request)
                        ? ServletRequestPathUtils.getParsedRequestPath(request)
                        : null;
        ServletRequestPathUtils.parseAndCache(request);
        try {
            chain = handlers.getObject().getHandler(request);
        } catch (Exception e) {
            return Optional.empty();
        } finally {
            ServletRequestPathUtils.setParsedRequestPath(before, request);
        }
        return chain != null && chain.getHandler() instanceof HandlerMethod handler
                ? Optional.of(of(handler, request))
                : Optional.empty();
    }

    /** What a request asks for of its handler, which was found for it. */
    public static Request of(HandlerMethod handler, HttpServletRequest request) {
        Audited audited = handler.getMethodAnnotation(Audited.class);
        AuditAction action = audited == null ? AuditAction.READ : audited.value();
        UUID target = action.target() == null ? null : idInUrlOf(request);
        return new Request(action, handler.getMethod().getName(), target);
    }

    private static @Nullable UUID idInUrlOf(HttpServletRequest request) {
        if (!(request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE)
                        instanceof Map<?, ?> variables)
                || !(variables.get("id") instanceof String id)) {
            return null;
        }
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            // Anything that the caller wrote. It names nothing.
            return null;
        }
    }
}
