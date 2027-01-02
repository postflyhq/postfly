package org.postfly.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.auth.ApiScopes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The handlers of the API, as the audit log knows them: every one that changes something names its
 * action, and no other does. A request with {@code POST} that changes nothing ({@link
 * ApiScopes#READS_BY_POST}) is a read. What asks the model names {@code ai.request}, each of them.
 */
@IntegrationTest
class AuditedHandlersTests {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlers;

    @Test
    void everyHandlerThatChangesSomethingNamesItsOwnAction() {
        List<String> problems = new ArrayList<>();
        Set<AuditAction> named = EnumSet.noneOf(AuditAction.class);
        int changing = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry :
                handlers.getHandlerMethods().entrySet()) {
            if (entry.getKey().getPathPatternsCondition().getPatternValues().stream()
                    .noneMatch(path -> path.startsWith("/api/"))) {
                continue;
            }
            Set<RequestMethod> methods = entry.getKey().getMethodsCondition().getMethods();
            Audited audited = entry.getValue().getMethodAnnotation(Audited.class);
            String handler = entry.getValue().getMethod().getName();
            boolean readsByPost =
                    methods.equals(Set.of(RequestMethod.POST))
                            && ApiScopes.READS_BY_POST.containsAll(
                                    entry.getKey().getPathPatternsCondition().getPatternValues());
            if (methods.equals(Set.of(RequestMethod.GET)) || readsByPost) {
                if (audited != null) {
                    problems.add(handler + " only reads, and names an action");
                }
                continue;
            }
            changing++;
            if (audited == null) {
                problems.add(handler + " names no action");
            } else if (audited.value() == AuditAction.AI_REQUEST) {
                // What asks the model: a refusal and a fault are noted as the question would be.
                named.add(audited.value());
                if (entry.getKey().getPathPatternsCondition().getPatternValues().stream()
                        .anyMatch(path -> !path.startsWith("/api/ai/"))) {
                    problems.add(handler + " asks the model outside /api/ai/");
                }
            } else if (!named.add(audited.value()) || audited.value() == AuditAction.READ) {
                problems.add(handler + " names " + audited.value() + ", which is not its own");
            }
        }

        assertThat(problems).isEmpty();
        assertThat(named)
                .as("every action but a read and a call of a tool is the action of a handler")
                .isEqualTo(
                        EnumSet.complementOf(
                                EnumSet.of(AuditAction.READ, AuditAction.MCP_TOOL_CALL)));
        assertThat(changing).isGreaterThan(20);
    }
}
