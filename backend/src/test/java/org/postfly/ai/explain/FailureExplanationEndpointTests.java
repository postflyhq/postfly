package org.postfly.ai.explain;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.assertError;
import static org.postfly.ApiAnswers.assertRefused;
import static org.postfly.ApiAnswers.bodyOf;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.ai.AiIntegrationTest;
import org.postfly.ai.ModelFake;
import org.postfly.audit.AuditEntry;
import org.postfly.audit.AuditEntryRepository;
import org.postfly.common.Header;
import org.postfly.connections.Connection;
import org.postfly.destinations.Destination;
import org.postfly.events.Event;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST /api/deliveries/{id}/explain} against the fake of the model: what the model is told,
 * what is shown of its answer, and that the answer is kept for the attempts of the delivery. The
 * settings of the tests send no values of a body. Every test asks the model as seldom as it can, as
 * the limit of the feature is shared.
 */
@AiIntegrationTest
class FailureExplanationEndpointTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    /** What the model answers, as the provider gives it. */
    private static final String EXPLAINED =
            """
            {"summary": "The destination refused every attempt with 401.",
             "likelyCause": "The token of the destination has expired.",
             "suggestedFixes": ["Set a new token in the Authorization header."],
             "confidence": "high"}
            """;

    private static final String EXPLAINED_AGAIN =
            """
            {"summary": "Asked again: the destination refuses the token.",
             "likelyCause": "The token was revoked.",
             "suggestedFixes": ["Create a new token.", "Send a test request."],
             "confidence": "medium"}
            """;

    /** What the destination answered, with a secret of each kind that a mask finds. */
    private static final String ANSWER_KEY = "acme_key_7Rm2Zq9Lw4Xv1Tp6Kb3Sd8Fj5Hc0Gn";

    private static final String EMAIL = "ops.lead@billing.test";

    private static final String JWT =
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJiaWxsaW5nIn0.q2Lk9Vf3Zx7Rm1Tp4Wb8Nc6Hd0Js5Ga";

    private static final String SNIPPET =
            "{\"error\": \"token expired\", \"key\": \"%s\", \"owner\": \"%s\", \"seen\": \"%s\"}"
                    .formatted(ANSWER_KEY, EMAIL, JWT);

    /** A part of the URL of the destination that never goes: its path and its query. */
    private static final String URL_PATH_TOKEN = "acme_path_Zq83LwVr27";

    private static final String URL_QUERY_TOKEN = "acme_query_Tp41KbSd96";

    private static final String URL =
            "https://billing.example.test/hooks/%s?token=%s"
                    .formatted(URL_PATH_TOKEN, URL_QUERY_TOKEN);

    /** A value of the body of the webhook, which does not go: the settings send its shape. */
    private static final String BODY_VALUE = "cus_Explain7Qm2Lw";

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private JdbcClient jdbc;

    @Autowired private AuditEntryRepository entries;

    private Cookie session;

    private Connection connection;

    private Event event;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        ModelFake.server().resetAll();
        session = TestAdmin.setUp(mvc);
        Source source = data.source("billing-explain");
        Destination destination = data.destination(URL);
        connection = data.connection(source, destination);
        event =
                data.event(
                        source,
                        "POST",
                        List.of(new Header("Content-Type", "application/json")),
                        ("{\"type\": \"invoice.paid\", \"customer\": \"%s\"}".formatted(BODY_VALUE))
                                .getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void explanationIsAnsweredWithWhatWasSentAndKeptForTheAttempts() {
        UUID delivery = failed(3);
        answer(json(EXPLAINED));

        MvcTestResult result = explain(delivery, null);

        assertThat(result).hasStatusOk();
        JsonNode explained = bodyOf(result);
        assertThat(explained.get("deliveryId").stringValue()).isEqualTo(delivery.toString());
        assertThat(explained.get("attemptCount").intValue()).isEqualTo(3);
        assertThat(explained.get("summary").stringValue())
                .isEqualTo("The destination refused every attempt with 401.");
        assertThat(explained.get("likelyCause").stringValue())
                .isEqualTo("The token of the destination has expired.");
        assertThat(explained.get("suggestedFixes"))
                .isEqualTo(JSON.readTree("[\"Set a new token in the Authorization header.\"]"));
        assertThat(explained.get("confidence").stringValue()).isEqualTo("high");
        assertThat(explained.get("cached").booleanValue()).isFalse();
        assertThat(explained.get("model").stringValue()).isEqualTo("gpt-test-2027-01-01");
        assertThat(explained.get("requests").intValue()).isEqualTo(1);

        // What the disclosure shows is what the provider got.
        JsonNode sent = onlyRequestSent();
        JsonNode disclosure = explained.get("sent");
        assertThat(disclosure).hasSize(1);
        assertThat(disclosure.get(0).get("prompt").stringValue())
                .isEqualTo("failure-explanation.v1");
        assertThat(disclosure.get(0).get("system").stringValue())
                .isEqualTo(sent.at("/messages/0/content").stringValue())
                .isEqualTo(FailureExplanations.SYSTEM.text());
        assertThat(disclosure.get(0).get("user").stringValue())
                .isEqualTo(sent.at("/messages/1/content").stringValue())
                .startsWith(FailureExplanations.ASKED);
        assertThat(sent.at("/response_format/json_schema/schema"))
                .isEqualTo(JSON.readTree(FailureExplanations.SCHEMA_JSON));
        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("ok");
        assertThat(entry.getDetails().get("feature").stringValue())
                .isEqualTo("failure_explanation");
        assertThat(entry.getDetails().toString()).doesNotContain("token").doesNotContain("401");

        // Asked again, by a key that may only read: the one that is kept, and no model is asked.
        String key = TestAdmin.createKey(mvc, session, "read");
        MvcTestResult again =
                mvc.post()
                        .uri("/api/deliveries/{id}/explain", delivery)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .exchange();

        assertThat(again).hasStatusOk();
        JsonNode kept = bodyOf(again);
        assertThat(kept.get("cached").booleanValue()).isTrue();
        for (String field :
                List.of(
                        "summary",
                        "likelyCause",
                        "suggestedFixes",
                        "confidence",
                        "createdAt",
                        "model",
                        "requests",
                        "sent")) {
            assertThat(kept.get(field)).as(field).isEqualTo(explained.get(field));
        }
        assertThat(ModelFake.requests()).hasSize(1);
        assertThat(entriesOfTheModel()).hasSize(1);
    }

    @Test
    void explanationIsAskedForAgainAfterAnotherAttemptOrWhenItIsRegenerated() {
        UUID delivery = failed(1);
        ModelFake.server()
                .stubFor(
                        post(urlPathEqualTo(ModelFake.PATH))
                                .inScenario("again")
                                .whenScenarioStateIs(Scenario.STARTED)
                                .willReturn(json(EXPLAINED))
                                .willSetStateTo("asked"));
        ModelFake.server()
                .stubFor(
                        post(urlPathEqualTo(ModelFake.PATH))
                                .inScenario("again")
                                .whenScenarioStateIs("asked")
                                .willReturn(json(EXPLAINED_AGAIN)));
        assertThat(explain(delivery, null)).hasStatusOk();

        anotherAttempt(delivery, 2);
        JsonNode afterTheAttempt = bodyOf(explain(delivery, null));

        assertThat(afterTheAttempt.get("cached").booleanValue()).isFalse();
        assertThat(afterTheAttempt.get("attemptCount").intValue()).isEqualTo(2);
        assertThat(afterTheAttempt.get("confidence").stringValue()).isEqualTo("medium");
        assertThat(ModelFake.requests()).hasSize(2);

        // Now it is kept for 2 attempts, and regenerate asks all the same.
        assertThat(bodyOf(explain(delivery, null)).get("cached").booleanValue()).isTrue();
        JsonNode regenerated = bodyOf(explain(delivery, "{\"regenerate\": true}"));

        assertThat(regenerated.get("cached").booleanValue()).isFalse();
        assertThat(ModelFake.requests()).hasSize(3);
        assertThat(entriesOfTheModel()).hasSize(3);
        assertThat(
                        jdbc.sql("SELECT count(*) FROM delivery_explanations")
                                .query(Long.class)
                                .single())
                .isEqualTo(1);
    }

    /**
     * The model is told the diagnosis, the latest attempts with what the destination answered
     * through the redaction, the host of the destination and its settings, the recent deliveries to
     * it and the shape of the body. Never the path or the query of its URL.
     */
    @Test
    void modelIsToldTheDiagnosisAndTheLatestAttemptsThroughTheRedaction() {
        UUID delivery = failed(FailureExplanations.ATTEMPTS + 2);
        JsonNode diagnosis =
                bodyOf(
                        TestAdmin.signedIn(
                                        mvc.get().uri("/api/deliveries/{id}/diagnosis", delivery),
                                        session)
                                .exchange());
        answer(json(EXPLAINED));

        assertThat(explain(delivery, null)).hasStatusOk();

        String user = onlyRequestSent().at("/messages/1/content").stringValue();
        JsonNode told = block(user, "diagnosis");
        for (String field : List.of("category", "summary", "scope", "evidence", "suggestions")) {
            assertThat(told.get(field)).as(field).isEqualTo(diagnosis.get(field));
        }
        assertThat(told.get("category").stringValue()).isEqualTo("auth_rejected");
        JsonNode attempts = block(user, "attempts");
        assertThat(attempts).hasSize(FailureExplanations.ATTEMPTS);
        assertThat(attempts.get(0).get("attemptNumber").intValue()).isEqualTo(3);
        JsonNode last = attempts.get(FailureExplanations.ATTEMPTS - 1);
        assertThat(last.get("statusCode").intValue()).isEqualTo(401);
        assertThat(last.get("responseSnippet").stringValue())
                .contains("token expired")
                .contains("[secret]")
                .contains("[email]")
                .contains("[jwt]");
        assertThat(last.get("responseHeaders").findValuesAsString("name"))
                .containsExactly("Content-Type");
        assertThat(last.get("error").stringValue())
                .isEqualTo("Refused at https://billing.example.test, with 401.");
        JsonNode destination = block(user, "destination");
        assertThat(destination.get("host").stringValue()).isEqualTo("billing.example.test");
        assertThat(destination.get("timeoutMs").intValue()).isPositive();
        assertThat(block(user, "recent").get("hours").intValue()).isEqualTo(24);
        JsonNode body = block(user, "event");
        assertThat(body.get("format").stringValue()).isEqualTo("json");
        assertThat(body.get("shape").get("$.customer").stringValue()).isEqualTo("string");
        block(user, "delivery");

        for (String never :
                List.of(
                        ANSWER_KEY,
                        EMAIL,
                        JWT,
                        URL_PATH_TOKEN,
                        URL_QUERY_TOKEN,
                        "/hooks",
                        "Set-Cookie",
                        "visit=",
                        BODY_VALUE,
                        "/in/billing-explain")) {
            assertThat(user).as("what went to the model").doesNotContain(never);
        }
    }

    @Test
    void answerIsShownStrippedAndCut() {
        UUID delivery = failed(1);
        List<String> fixes = new ArrayList<>();
        for (int fix = 1; fix <= FailureExplanations.FIXES_MAX + 2; fix++) {
            fixes.add(fix == 2 ? "   " : "  Fix number %d.  ".formatted(fix));
        }
        String long_ = "a".repeat(FailureExplanations.WORDS_MAX + 20);
        answer(
                json(
                        """
                        {"summary": "%s", "likelyCause": "  Spaces around.  ",
                         "suggestedFixes": %s, "confidence": "low"}
                        """
                                .formatted(long_, JSON.writeValueAsString(fixes))));

        JsonNode explained = bodyOf(explain(delivery, null));

        assertThat(explained.get("summary").stringValue())
                .isEqualTo("a".repeat(FailureExplanations.WORDS_MAX) + "…");
        assertThat(explained.get("likelyCause").stringValue()).isEqualTo("Spaces around.");
        assertThat(explained.get("suggestedFixes"))
                .hasSize(FailureExplanations.FIXES_MAX)
                .first()
                .isEqualTo(JSON.readTree("\"Fix number 1.\""));
        assertThat(explained.get("suggestedFixes").get(1).stringValue()).isEqualTo("Fix number 3.");
    }

    @Test
    void modelThatFailsKeepsNothing() {
        UUID delivery = failed(1);
        answer(aResponse().withStatus(500).withBody("{\"error\": {\"message\": \"down\"}}"));

        MvcTestResult result = explain(delivery, null);

        assertThat(result.getResponse().getStatus()).isEqualTo(502);
        assertThat(
                        jdbc.sql("SELECT count(*) FROM delivery_explanations")
                                .query(Long.class)
                                .single())
                .isZero();
        assertThat(onlyEntry().getResult()).isEqualTo("error");
    }

    @Test
    void whatCannotBeExplainedIsRefusedBeforeTheModelIsAsked() {
        UUID succeeded = failed(1);
        jdbc.sql(
                        "UPDATE delivery_attempts SET status_code = 200 WHERE delivery_id = ?;"
                                + " UPDATE deliveries SET state = 'SUCCEEDED' WHERE id = ?")
                .params(succeeded, succeeded)
                .update();
        UUID failing = failed(1);

        assertError(
                explain(succeeded, null),
                HttpStatus.CONFLICT,
                "delivery_not_failed",
                "The latest attempt of this delivery did not fail, so there is nothing to"
                        + " diagnose.");
        assertThat(explain(UUID.randomUUID(), null)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(explain(failing, "{\"regenerat\": true}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(explain(failing, "{\"regenerate\": \"yes\"}")).hasStatus(HttpStatus.BAD_REQUEST);
        assertRefused(
                explain(failing, "{\"regenerate\": null}"),
                "regenerate",
                "The value of regenerate must be true or false.");
        assertThat(ModelFake.requests()).isEmpty();
    }

    @Test
    void explanationGoesWithItsDelivery() {
        UUID delivery = failed(1);
        answer(json(EXPLAINED));
        assertThat(explain(delivery, null)).hasStatusOk();

        jdbc.sql("DELETE FROM events WHERE id = ?").param(event.getId()).update();

        assertThat(
                        jdbc.sql("SELECT count(*) FROM delivery_explanations")
                                .query(Long.class)
                                .single())
                .isZero();
    }

    // Helpers

    /**
     * Stores a delivery of the event that failed for good after that many attempts, each refused
     * with 401 and an answer with secrets in it, in its headers and in its body.
     */
    private UUID failed(int attempts) {
        Instant start = Instant.now().minusSeconds(3600);
        UUID id = data.delivery(event, connection).getId();
        jdbc.sql(
                        """
                        UPDATE deliveries
                        SET state = 'FAILED', attempt_count = ?, next_attempt_at = NULL,
                            last_status = 401, updated_at = ?
                        WHERE id = ?
                        """)
                .params(attempts, start.plusSeconds(60L * attempts).atOffset(ZoneOffset.UTC), id)
                .update();
        for (int number = 1; number <= attempts; number++) {
            attempt(id, number, start.plusSeconds(60L * number));
        }
        return id;
    }

    private void attempt(UUID delivery, int number, Instant at) {
        jdbc.sql(
                        """
                        INSERT INTO delivery_attempts
                          (delivery_id, attempt_number, attempted_at, status_code, duration_ms,
                           response_headers, response_snippet, error)
                        VALUES (?, ?, ?, 401, 35, CAST(? AS jsonb), ?, ?)
                        """)
                .params(
                        delivery,
                        number,
                        at.atOffset(ZoneOffset.UTC),
                        "[[\"Content-Type\", \"application/json\"],"
                                + " [\"Set-Cookie\", \"visit=Zk4Pw9Lr2Tx7Mq1Vn6Bh3Sd8\"]]",
                        SNIPPET,
                        "Refused at %s, with 401.".formatted(URL))
                .update();
    }

    private void anotherAttempt(UUID delivery, int number) {
        attempt(delivery, number, Instant.now().minusSeconds(10));
        jdbc.sql("UPDATE deliveries SET attempt_count = ?, updated_at = now() WHERE id = ?")
                .params(number, delivery)
                .update();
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

    private static void answer(ResponseDefinitionBuilder answer) {
        ModelFake.server().stubFor(post(urlPathEqualTo(ModelFake.PATH)).willReturn(answer));
    }

    private static ResponseDefinitionBuilder json(String answer) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody(ModelFake.answer(answer));
    }

    private static JsonNode onlyRequestSent() {
        assertThat(ModelFake.requests()).hasSize(1);
        return JSON.readTree(ModelFake.requests().getFirst().getBodyAsString());
    }

    /** The data of a block of the message, by its name. */
    private static JsonNode block(String message, String name) {
        int start = message.indexOf("<<<DATA " + name + " ");
        assertThat(start).as("the block %s", name).isNotNegative();
        int from = message.indexOf('\n', start) + 1;
        int to = message.indexOf("\n<<<END ", from);
        return JSON.readTree(message.substring(from, to));
    }

    private List<AuditEntry> entriesOfTheModel() {
        return entries.findAll().stream()
                .filter(entry -> entry.getAction().equals("ai.request"))
                .toList();
    }

    /** The one entry of the audit log about a question to the model. */
    private AuditEntry onlyEntry() {
        List<AuditEntry> noted = entriesOfTheModel();
        assertThat(noted).hasSize(1);
        return noted.getFirst();
    }
}
