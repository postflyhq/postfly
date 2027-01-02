package org.postfly.ai;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.TestData;
import org.postfly.ai.explain.FailureExplanations;
import org.postfly.ai.redact.RedactPath;
import org.postfly.ai.redact.Redaction;
import org.postfly.ai.redact.Redactor;
import org.postfly.ai.redact.WebhookSample;
import org.postfly.common.Header;
import org.postfly.common.RedactedHeaders;
import org.postfly.delivery.DiagnosisService;
import org.postfly.events.Event;
import org.postfly.sources.DedupeMode;
import org.postfly.sources.Source;
import org.postfly.sources.SourceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * What goes to a model of a webhook and of the answer of a destination, as a feature sends it:
 * through the redaction, into the blocks of the message. No secret that the webhook or the answer
 * had gets to the provider, in the shape and with the values, and the key of the provider is in its
 * header alone.
 */
@AiIntegrationTest
class AiSecretsTests {

    /** What a webhook brought that must not go, each a secret of its own kind. */
    private static final String BEARER = "tok_live_4Fq9Zr2Wm7Xp1Lk8Ns3Dv6Hb";

    private static final String SIGNATURE =
            "sha256=9f2b6c1e8d4a7f3b0c5e2d9a6b1f4c8e7d3a0b5c2f9e6d1a4b7c0e3f8a5d2b91";

    private static final String ACK_TOKEN = "pfack_Qv3Lm8Zr1Xw6Tn4Kp9Bs2Jh7Fd5Gc0Ya";

    private static final String COOKIE = "session=Zk4Pw9Lr2Tx7Mq1Vn6Bh3Sd8Fg5Jc0Ka";

    private static final String API_KEY = "ak_7Hn2Vq9Lw4Xr1Zp6Tm3Kb8Sd5Fj0Gc";

    private static final String QUERY_TOKEN = "qt_8Lm3Zq6Wr1Xp9Tn4Vk2Bs7Hd5Fg0Jc";

    private static final String CARD = "4242 4242 4242 4242";

    private static final String EMAIL = "jane.doe@customer.test";

    private static final String JWT =
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0"
                    + ".dBjftJeZ4CVPmB92K27uhbUJU1p1r_wW1gFWFOEjXk";

    private static final String BODY_KEY = "acme_key_51Hx9Qm2Lw7Vr4Zp1Tk8Nb3Sd6Fj";

    private static final String REDACTED_PATH_VALUE = "a value that a path of the settings hides";

    private static final String ANSWER_TOKEN = "acme_tok_9Zq2Lw7Vr4Xp1Tm8Kb3Sd6Fj0GcHn";

    private static final List<String> SECRETS =
            List.of(
                    BEARER,
                    SIGNATURE.substring("sha256=".length()),
                    ACK_TOKEN,
                    COOKIE,
                    API_KEY,
                    QUERY_TOKEN,
                    "4242424242424242",
                    CARD,
                    EMAIL,
                    JWT,
                    BODY_KEY,
                    REDACTED_PATH_VALUE,
                    ANSWER_TOKEN,
                    ModelFake.KEY);

    /** The headers that carry a secret, of the webhook and of the answer. */
    private static final List<String> SECRET_HEADERS =
            List.of(
                    "Authorization",
                    "X-Shop-Check",
                    "Postfly-Ack-Token",
                    "Cookie",
                    "X-Api-Key",
                    "Set-Cookie");

    private static final AnswerSchema SCHEMA =
            AnswerSchema.of(
                    """
                    {"type": "object", "properties": {"ok": {"type": "boolean"}},
                     "required": ["ok"], "additionalProperties": false}
                    """);

    @Autowired private AiClient ai;

    @Autowired private Redactor redactor;

    @Autowired private RedactedHeaders redactedHeaders;

    @Autowired private SourceService sources;

    @Autowired private TestData data;

    @Autowired private JdbcClient jdbc;

    @Autowired private DiagnosisService diagnoses;

    @Autowired private FailureExplanations explanations;

    @BeforeEach
    void startEmpty() {
        data.deleteEverything();
        ModelFake.server().resetAll();
        ModelFake.server()
                .stubFor(
                        post(urlPathEqualTo(ModelFake.PATH))
                                .willReturn(
                                        aResponse()
                                                .withStatus(200)
                                                .withHeader("Content-Type", "application/json")
                                                .withBody(ModelFake.answer("{\"ok\": true}"))));
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void noSecretOfAWebhookOrOfAnAnswerGetsToTheModel() {
        Event event = webhookWithASecretOfEveryKind();
        // The redaction of the settings, which sends the shape alone, and one that sends the
        // values, masked, with a path that is hidden as a whole.
        Redactor withValues =
                new Redactor(
                        new Redaction(true, RedactPath.parseAll("$.customer.note")),
                        redactedHeaders);
        assertThat(redactor.includesValues()).isFalse();

        ai.generate(AiFeature.TEST, promptOf(event, redactor), SCHEMA);
        ai.generate(AiFeature.TEST, promptOf(event, withValues), SCHEMA);

        List<LoggedRequest> sent = ModelFake.requests();
        assertThat(sent).hasSize(2);
        for (LoggedRequest request : sent) {
            String body = request.getBodyAsString();
            for (String secret : SECRETS) {
                assertThat(body).as("what went to the model").doesNotContain(secret);
            }
            // Neither the address of the source nor its query.
            assertThat(body).doesNotContain("/in/ai-secrets").doesNotContain("from=source");
            // A header that carries a secret goes without its name too, so that no masking
            // hides that it went: the one of the signature has no word of a secret in its name.
            for (String left : SECRET_HEADERS) {
                assertThat(body).as("what went to the model").doesNotContainIgnoringCase(left);
            }
            assertThat(body).contains("Content-Type").contains("X-Callback");
            assertThat(request.getHeader("Authorization")).isEqualTo("Bearer " + ModelFake.KEY);
        }
        // What the values had that is no secret went with them, so that the check has looked.
        assertThat(sent.get(1).getBodyAsString())
                .contains("order.paid")
                .contains("[card]")
                .contains("[email]")
                .contains("[jwt]")
                .contains("[redacted]")
                .contains("[secret]");
        assertThat(sent.get(0).getBodyAsString())
                .contains("customer.note")
                .doesNotContain("[card]");
    }

    /**
     * What a suggestion of filter rules is told of the recent webhooks of a source together: their
     * headers and their bodies, as the same redaction leaves them.
     */
    @Test
    void noSecretOfAWebhookGetsToTheModelInWhatASuggestionIsToldOfTheWebhooks() {
        Event event = webhookWithASecretOfEveryKind();
        Redactor withValues =
                new Redactor(
                        new Redaction(true, RedactPath.parseAll("$.customer.note")),
                        redactedHeaders);

        for (Redactor redaction : List.of(redactor, withValues)) {
            WebhookSample sample =
                    new WebhookSample(
                            redaction, sources.signatureHeadersOf(event.getSource().getId()));
            sample.add(event.getHeaders(), event.getBody(), Optional.of("order.paid"));
            sample.add(event.getHeaders(), event.getBody(), Optional.empty());
            ai.generate(
                    AiFeature.TEST,
                    AiPrompt.of(
                            SystemPrompt.load("test.v1"),
                            UserContent.builder()
                                    .text("Suggest filter rules for the paid orders.")
                                    .data("webhooks", sample.toJson())
                                    .build()),
                    SCHEMA);
        }

        List<LoggedRequest> sent = ModelFake.requests();
        assertThat(sent).hasSize(2);
        for (LoggedRequest request : sent) {
            String body = request.getBodyAsString();
            for (String secret : SECRETS) {
                assertThat(body).as("what went to the model").doesNotContain(secret);
            }
            for (String left : SECRET_HEADERS) {
                assertThat(body).as("what went to the model").doesNotContainIgnoringCase(left);
            }
            assertThat(body)
                    .contains("Content-Type")
                    .contains("X-Callback")
                    .contains("$.customer.note")
                    .contains("order.paid");
        }
        assertThat(sent.get(1).getBodyAsString())
                .contains("[card]")
                .contains("[email]")
                .contains("[jwt]")
                .contains("[redacted]")
                .contains("[secret]");
        assertThat(sent.get(0).getBodyAsString()).doesNotContain("[card]");
    }

    /**
     * What the explanation of a failure is told: the attempts of a delivery with what the
     * destination answered, the address of the destination and the body of its webhook, as the
     * feature sends them.
     */
    @Test
    void noSecretOfADeliveryGetsToTheModelInAnExplanationOfItsFailure() {
        ModelFake.server()
                .stubFor(
                        post(urlPathEqualTo(ModelFake.PATH))
                                .willReturn(
                                        aResponse()
                                                .withStatus(200)
                                                .withHeader("Content-Type", "application/json")
                                                .withBody(
                                                        ModelFake.answer(
                                                                """
                                                                {"summary": "It fails.",
                                                                 "likelyCause": "A fault.",
                                                                 "suggestedFixes": [],
                                                                 "confidence": "low"}
                                                                """))));
        Event event = webhookWithASecretOfEveryKind();
        String url = "https://shop.test/hooks/" + API_KEY + "?token=" + QUERY_TOKEN;
        UUID delivery =
                data.delivery(event, data.connection(event.getSource(), data.destination(url)))
                        .getId();
        jdbc.sql(
                        """
                        UPDATE deliveries
                        SET state = 'FAILED', attempt_count = 1, next_attempt_at = NULL,
                            last_status = 500, updated_at = now()
                        WHERE id = ?
                        """)
                .param(delivery)
                .update();
        jdbc.sql(
                        """
                        INSERT INTO delivery_attempts
                          (delivery_id, attempt_number, status_code, duration_ms,
                           response_headers, response_snippet, error, ack_status, ack_message)
                        VALUES (?, 1, 500, 40, CAST(? AS jsonb), ?, ?, 'failed', ?)
                        """)
                .params(
                        delivery,
                        "[[\"Content-Type\", \"application/json\"], [\"Set-Cookie\", \"%s\"],"
                                        .formatted(COOKIE)
                                + " [\"X-Api-Key\", \"%s\"]]".formatted(API_KEY),
                        "{\"error\": \"The key %s of %s is not valid: %s, %s.\"}"
                                .formatted(ANSWER_TOKEN, EMAIL, JWT, CARD),
                        "The request to %s failed.".formatted(url),
                        "Bearer " + BEARER + " was refused.")
                .update();
        DiagnosisService.Diagnosed diagnosed = diagnoses.diagnose(delivery);

        explanations.explain(diagnosed.delivery(), diagnosed.diagnosis(), true);

        List<LoggedRequest> sent = ModelFake.requests();
        assertThat(sent).hasSize(1);
        String body = sent.getFirst().getBodyAsString();
        for (String secret : SECRETS) {
            assertThat(body).as("what went to the model").doesNotContain(secret);
        }
        for (String left : SECRET_HEADERS) {
            assertThat(body).as("what went to the model").doesNotContainIgnoringCase(left);
        }
        assertThat(body)
                .doesNotContain("/hooks")
                .doesNotContain("/in/ai-secrets")
                .contains("https://shop.test")
                .contains("[email]")
                .contains("[jwt]")
                .contains("[card]")
                .contains("[secret]")
                .contains("customer.note");
    }

    private Event webhookWithASecretOfEveryKind() {
        Source source =
                data.source(
                        "ai-secrets",
                        "Shop",
                        "hmac",
                        data.json("{\"header\": \"X-Shop-Check\", \"prefix\": \"sha256=\"}"),
                        null,
                        DedupeMode.NONE,
                        null,
                        true);
        String body =
                """
                {"type": "order.paid",
                 "customer": {"email": "%s", "card": "%s", "note": "%s"},
                 "auth": {"session": "%s"},
                 "api_key": "%s",
                 "lines": [{"text": "Paid with %s"}]}
                """
                        .formatted(EMAIL, CARD, REDACTED_PATH_VALUE, JWT, BODY_KEY, CARD);
        return data.event(
                source,
                "POST",
                List.of(
                        new Header("Content-Type", "application/json"),
                        new Header("Authorization", "Bearer " + BEARER),
                        // The header of the signature has no word of a secret in its name.
                        new Header("X-Shop-Check", SIGNATURE),
                        new Header("Postfly-Ack-Token", ACK_TOKEN),
                        new Header("Cookie", COOKIE),
                        new Header("X-Api-Key", API_KEY),
                        new Header("X-Callback", "https://shop.test/back?token=" + QUERY_TOKEN)),
                body.getBytes(StandardCharsets.UTF_8));
    }

    /** The message of a feature about a webhook that a destination answered. */
    private AiPrompt promptOf(Event event, Redactor redaction) {
        ObjectNode webhook = JsonNodeFactory.instance.objectNode();
        webhook.put("method", event.getMethod());
        webhook.set(
                "headers",
                redaction.requestHeaders(
                        event.getHeaders(), sources.signatureHeadersOf(event.getSource().getId())));
        webhook.set("body", redaction.body(event.getBody()));
        ObjectNode answer = JsonNodeFactory.instance.objectNode();
        answer.put("statusCode", 401);
        answer.set(
                "headers",
                redaction.responseHeaders(
                        List.of(
                                new Header("Content-Type", "application/json"),
                                new Header("Set-Cookie", COOKIE))));
        answer.put(
                "body",
                redaction.snippet(
                        ("{\"error\": \"The key " + ANSWER_TOKEN + " is not valid.\"}")
                                .getBytes(StandardCharsets.UTF_8)));
        return AiPrompt.of(
                SystemPrompt.load("test.v1"),
                UserContent.builder()
                        .text("Say why the destination refused the webhook.")
                        .data("webhook", webhook)
                        .data("answer", answer)
                        .build());
    }
}
