package org.postfly.audit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Notes a change that a known caller asked for and that Postfly failed at, because of a fault of
 * its own. Its transaction is gone with what it would have noted, so this is noted after it.
 *
 * <p>A fault is answered with {@code 500}. A {@code 502}, {@code 503} or {@code 504} says that a
 * server that Postfly asked failed, such as the provider of a model, and what asked it notes that
 * itself.
 */
class AuditFaults implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AuditFaults.class);

    private final AuditLog audit;

    AuditFaults(AuditLog audit) {
        this.audit = audit;
    }

    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            @Nullable Exception exception) {
        if (response.getStatus() != HttpStatus.INTERNAL_SERVER_ERROR.value()
                || !(handler instanceof HandlerMethod method)
                || !method.hasMethodAnnotation(Audited.class)) {
            return;
        }
        AuditLog.knownCaller()
                .ifPresent(actor -> {
                    AuditedRequests.Request asked = AuditedRequests.of(method, request);
                    try {
                        audit.error(actor, asked.action(), asked.targetId(), asked.details());
                    } catch (RuntimeException e) {
                        // Most likely the fault that the request failed at, which the log has.
                        // Not its words: they can repeat the row, with the address of a user.
                        log.warn(
                                "The audit log could not note a change that failed: {}",
                                e.getClass().getName());
                    }
                });
    }
}
