package org.postfly.audit;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

class AuditFaultsTests {

    private static final UUID ID = UUID.fromString("0193a6b2-7c1e-7000-8000-000000000001");
    private static final Actor ADMIN = Actor.user(ID, "admin@example.test");

    private final AuditLog audit = mock(AuditLog.class);
    private final AuditFaults faults = new AuditFaults(audit);
    private final MockHttpServletRequest request =
            new MockHttpServletRequest("DELETE", "/api/sources/" + ID);
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    /** Handlers, as a controller has them. */
    static class Handlers {

        @Audited(AuditAction.SOURCE_DELETE)
        void deleteSource() {}

        void listSources() {}
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void changeThatFailsAtAFaultOfPostflyIsNotedAsAnError() throws Exception {
        signedIn();
        request.setAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("id", "" + ID));
        response.setStatus(500);

        faults.afterCompletion(request, response, handler("deleteSource"), null);

        verify(audit)
                .error(
                        ADMIN,
                        AuditAction.SOURCE_DELETE,
                        ID,
                        Map.of(AuditedRequests.OPERATION, "deleteSource"));
    }

    @Test
    void changeThatIsDoneOrRefusedIsNotAFault() throws Exception {
        signedIn();
        for (int status : new int[] {200, 204, 400, 404, 409}) {
            response.setStatus(status);

            faults.afterCompletion(request, response, handler("deleteSource"), null);
        }

        verifyNoInteractions(audit);
    }

    /** What asked a server that failed, such as the provider of a model, notes that itself. */
    @Test
    void serverThatPostflyAskedAndThatFailedIsNoFaultOfPostfly() throws Exception {
        signedIn();
        for (int status : new int[] {502, 503, 504}) {
            response.setStatus(status);

            faults.afterCompletion(request, response, handler("deleteSource"), null);
        }

        verifyNoInteractions(audit);
    }

    @Test
    void readThatFailsIsNotNoted() throws Exception {
        signedIn();
        response.setStatus(500);

        faults.afterCompletion(request, response, handler("listSources"), null);

        verifyNoInteractions(audit);
    }

    @Test
    void faultOfARequestWhoseCallerIsNotKnownIsNotNoted() throws Exception {
        response.setStatus(500);

        faults.afterCompletion(request, response, handler("deleteSource"), null);

        verifyNoInteractions(audit);
    }

    private static void signedIn() {
        Acting admin = () -> ADMIN;
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(admin, null, "ROLE_ADMIN"));
    }

    private static HandlerMethod handler(String name) throws NoSuchMethodException {
        return new HandlerMethod(new Handlers(), Handlers.class.getDeclaredMethod(name));
    }
}
