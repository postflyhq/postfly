package org.postfly.ai.explain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.assertError;
import static org.postfly.ApiAnswers.assertRefused;

import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.audit.AuditEntryRepository;
import org.postfly.connections.Connection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * {@code POST /api/deliveries/{id}/explain} while the AI features are off: what the request names
 * is checked first, and then it is refused, with no model to ask. The diagnosis needs no model.
 */
@IntegrationTest
class FailureExplanationDisabledTests {

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private AuditEntryRepository entries;

    private Cookie session;

    private Connection connection;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        connection = data.connection(data.source("explain-off"), data.destination());
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void failedDeliveryHasItsDiagnosisAndNoExplanation() {
        UUID failed = data.failedDelivery(connection, 500);

        assertThat(
                        TestAdmin.signedIn(
                                        mvc.get().uri("/api/deliveries/{id}/diagnosis", failed),
                                        session)
                                .exchange())
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.category")
                .isEqualTo("server_error");
        assertError(
                explain(failed, null),
                HttpStatus.CONFLICT,
                "ai_disabled",
                "The AI features are off. POSTFLY_AI_ENABLED turns them on.");
        // No question went, so none is noted: a 409 is noted by nobody.
        assertThat(entries.findAll()).noneMatch(entry -> entry.getAction().equals("ai.request"));
    }

    @Test
    void whatTheRequestNamesIsCheckedFirst() {
        UUID pending = data.delivery(data.event(connection.getSource()), connection).getId();
        UUID failed = data.failedDelivery(connection, 500);

        assertError(
                explain(UUID.randomUUID(), null),
                HttpStatus.NOT_FOUND,
                "not_found",
                "There is no delivery with this id.");
        assertError(
                explain(pending, null),
                HttpStatus.CONFLICT,
                "delivery_not_failed",
                "This delivery has no attempt yet, so there is nothing to diagnose.");
        assertRefused(
                explain(failed, "{\"regenerate\": 1}"),
                "regenerate",
                "The value of regenerate must be true or false.");
    }

    private MvcTestResult explain(UUID delivery, String body) {
        var request =
                TestAdmin.signedIn(
                        mvc.post().uri("/api/deliveries/{id}/explain", delivery), session);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return request.exchange();
    }
}
