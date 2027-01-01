package org.postfly.ai;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import jakarta.servlet.http.Cookie;
import java.io.UnsupportedEncodingException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.postfly.ApiAnswers;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.audit.AuditEntry;
import org.postfly.audit.AuditEntryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST /api/ai/test} against the fake of the model: what it sends, what it answers, and what
 * it notes. Every test asks the model once at most, as the limit of the feature is shared.
 */
@AiIntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class AiTestEndpointTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private AuditEntryRepository entries;

    @Autowired private AiUsageRepository usage;

    @Autowired private Clock clock;

    @Value("${POSTFLY_METRICS_TOKEN}")
    private String metricsToken;

    private Cookie session;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        ModelFake.server().resetAll();
        session = TestAdmin.setUp(mvc);
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void testAsksTheModelAndShowsWhatWentToItByteForByte(CapturedOutput output) throws Exception {
        answer(json(200, ModelFake.answer("{\"ok\": true, \"reply\": \"pong\"}")));
        double before = count("ok");

        MvcTestResult result = test();

        assertThat(result).hasStatusOk();
        JsonNode answer = ApiAnswers.bodyOf(result);
        assertThat(answer.get("model").stringValue()).isEqualTo("gpt-test-2027-01-01");
        assertThat(answer.get("requests").intValue()).isEqualTo(1);
        assertThat(answer.get("inputTokens").intValue()).isEqualTo(12);
        assertThat(answer.get("outputTokens").intValue()).isEqualTo(5);
        assertThat(answer.get("reply").stringValue()).isEqualTo("pong");
        assertThat(answer.get("durationMs").isIntegralNumber()).isTrue();
        List<JsonNode> sent = bodiesSent();
        assertThat(sent).hasSize(1);
        JsonNode messages = sent.getFirst().get("messages");
        assertThat(messages).hasSize(2);
        // What the disclosure shows is what the provider got.
        JsonNode disclosure = answer.get("sent");
        assertThat(disclosure.get("prompt").stringValue()).isEqualTo("test.v1");
        assertThat(disclosure.get("system").stringValue())
                .isEqualTo(messages.get(0).get("content").stringValue())
                .isEqualTo(AiTestController.SYSTEM.text());
        assertThat(disclosure.get("user").stringValue())
                .isEqualTo(messages.get(1).get("content").stringValue())
                .isEqualTo(AiTestController.MESSAGE);
        assertThat(ModelFake.requests().getFirst().getHeader("Authorization"))
                .isEqualTo("Bearer " + ModelFake.KEY);
        assertThat(ApiAnswers.textOf(result)).doesNotContain(ModelFake.KEY);
        assertThat(output.getAll()).doesNotContain(ModelFake.KEY);

        AuditEntry entry = onlyEntry();
        assertThat(entry.getAction()).isEqualTo("ai.request");
        assertThat(entry.getResult()).isEqualTo("ok");
        assertThat(entry.getActorType()).isEqualTo("user");
        assertThat(entry.getActorLabel()).isEqualTo(TestAdmin.EMAIL);
        assertThat(entry.getDetails().get("model").stringValue()).isEqualTo(ModelFake.MODEL);
        assertThat(entry.getDetails().toString())
                .doesNotContain("pong")
                .doesNotContain(AiTestController.SYSTEM.text());
        assertThat(count("ok")).isEqualTo(before + 1);
        assertThat(usage.requestsOn(today())).isEqualTo(1);
    }

    @Test
    void answerThatIsNoJsonIsAskedForOnceMoreAndThenRefused() throws Exception {
        answer(json(200, ModelFake.answer("Sure! {\"ok\": true")));
        double before = count("invalid_answer");

        MvcTestResult result = test();

        ApiAnswers.assertError(
                result,
                HttpStatus.BAD_GATEWAY,
                "ai_invalid_answer",
                "The model returned an invalid answer.");
        assertThat(ModelFake.requests()).hasSize(2);
        assertThat(usage.requestsOn(today())).isEqualTo(2);
        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("error");
        assertThat(entry.getDetails().get("aiError").stringValue()).isEqualTo("invalid_answer");
        assertThat(entry.getDetails().get("requests").intValue()).isEqualTo(2);
        assertThat(count("invalid_answer")).isEqualTo(before + 1);
    }

    /** The words of the provider go nowhere: they can repeat a part of the key. */
    @Test
    void refusalOfTheProviderIsABadGatewayInWordsOfPostfly(CapturedOutput output) {
        answer(
                json(
                        401,
                        """
                        {"error": {"type": "invalid_request_error", "code": "invalid_api_key",
                         "message": "Incorrect API key provided: sk-test-****Tz"}}
                        """));

        MvcTestResult result = test();

        assertThat(result).hasStatus(HttpStatus.BAD_GATEWAY);
        JsonNode error = ApiAnswers.bodyOf(result).get("error");
        assertThat(error.get("code").stringValue()).isEqualTo("ai_refused");
        assertThat(error.get("message").stringValue())
                .isEqualTo("The AI provider refused the request.");
        assertThat(error.get("details")).isEqualTo(JSON.readTree("{\"status\": 401}"));
        assertThat(output.getAll())
                .doesNotContain("Incorrect API key")
                .doesNotContain(ModelFake.KEY)
                // Not a fault of Postfly, which would be logged with its trace.
                .doesNotContain("by a fault in Postfly");
        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("error");
        assertThat(entry.getDetails().get("statusCode").intValue()).isEqualTo(401);
    }

    @Test
    void providerWithTooManyRequestsSaysWhenToAskAgain() {
        answer(
                json(429, "{\"error\": {\"type\": \"rate_limit\", \"message\": \"Slow down.\"}}")
                        .withHeader("retry-after", "7"));

        MvcTestResult result = test();

        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(result.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("7");
        JsonNode error = ApiAnswers.bodyOf(result).get("error");
        assertThat(error.get("code").stringValue()).isEqualTo("ai_rate_limited");
        assertThat(error.get("details"))
                .isEqualTo(JSON.readTree("{\"status\": 429, \"retryAfterSeconds\": 7}"));
    }

    @Test
    void providerThatCannotBeReachedIsABadGateway() {
        answer(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));

        MvcTestResult result = test();

        ApiAnswers.assertError(
                result,
                HttpStatus.BAD_GATEWAY,
                "ai_unreachable",
                "The AI provider is unreachable.");
        assertThat(onlyEntry().getDetails().get("aiError").stringValue()).isEqualTo("unreachable");
    }

    /** A day whose requests went asks nothing of the model, until the day of UTC is over. */
    @Test
    void dayWhoseRequestsWentAsksNothing() throws Exception {
        answer(json(200, ModelFake.answer("{\"ok\": true, \"reply\": \"pong\"}")));
        usage.saveAndFlush(new AiUsage(today(), AiSettings.DEFAULT_DAILY_LIMIT));
        double before = count("daily_limit");

        Instant asked = clock.instant();
        MvcTestResult result = test();

        assertThat(result).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
        JsonNode error = ApiAnswers.bodyOf(result).get("error");
        assertThat(error.get("code").stringValue()).isEqualTo("ai_daily_limit");
        assertThat(error.get("message").stringValue()).isEqualTo("The daily AI limit is reached.");
        long untilTomorrow =
                Duration.between(asked, today().plusDays(1).atStartOfDay(ZoneOffset.UTC))
                        .toSeconds();
        long wait = error.at("/details/retryAfterSeconds").longValue();
        assertThat(wait).isBetween(untilTomorrow - 5, untilTomorrow + 1);
        assertThat(result.getResponse().getHeader(HttpHeaders.RETRY_AFTER))
                .isEqualTo(Long.toString(wait));
        assertThat(ModelFake.requests()).isEmpty();
        assertThat(entries.findAll()).noneMatch(entry -> entry.getAction().equals("ai.request"));
        assertThat(count("daily_limit")).isEqualTo(before + 1);
        assertThat(usage.requestsOn(today())).isEqualTo(AiSettings.DEFAULT_DAILY_LIMIT);
    }

    /** A test costs a request, so a key that may only read may not make one. */
    @Test
    void keyThatMayOnlyReadMayNotTest() {
        String key = TestAdmin.createKey(mvc, session, "read");

        MvcTestResult result =
                mvc.post()
                        .uri("/api/ai/test")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .exchange();

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(ApiAnswers.bodyOf(result).at("/error/code").stringValue())
                .isEqualTo("insufficient_scope");
        assertThat(ModelFake.requests()).isEmpty();
        List<AuditEntry> noted =
                entries.findAll().stream()
                        .filter(entry -> entry.getAction().equals("ai.request"))
                        .toList();
        assertThat(noted).hasSize(1);
        assertThat(noted.getFirst().getResult()).isEqualTo("denied");
    }

    @Test
    void testTakesNoFields() {
        MvcTestResult result =
                TestAdmin.signedIn(mvc.post().uri("/api/ai/test"), session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prompt\": \"Say something else.\"}")
                        .exchange();

        ApiAnswers.assertRefused(result, null, "This URL takes no fields.");
        assertThat(ModelFake.requests()).isEmpty();
    }

    @Test
    void statusShowsTheFeaturesThatAreOn() {
        MvcTestResult result =
                TestAdmin.signedIn(mvc.get().uri("/api/ai/status"), session).exchange();

        assertThat(result).hasStatusOk();
        JsonNode status = ApiAnswers.bodyOf(result);
        assertThat(status.get("enabled").booleanValue()).isTrue();
        assertThat(status.get("provider").stringValue()).isEqualTo("openai");
        assertThat(status.get("model").stringValue()).isEqualTo(ModelFake.MODEL);
        assertThat(status.get("baseUrlHost").stringValue())
                .isEqualTo("127.0.0.1:" + ModelFake.server().port());
        assertThat(ApiAnswers.textOf(result)).doesNotContain(ModelFake.KEY);
    }

    private MvcTestResult test() {
        return TestAdmin.signedIn(mvc.post().uri("/api/ai/test"), session).exchange();
    }

    private static void answer(ResponseDefinitionBuilder answer) {
        ModelFake.server().stubFor(post(urlPathEqualTo(ModelFake.PATH)).willReturn(answer));
    }

    private static ResponseDefinitionBuilder json(int status, String body) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    private static List<JsonNode> bodiesSent() {
        return ModelFake.requests().stream()
                .map(request -> JSON.readTree(request.getBodyAsString()))
                .toList();
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    /** The one entry of the audit log about a question to the model. */
    private AuditEntry onlyEntry() {
        List<AuditEntry> noted =
                entries.findAll().stream()
                        .filter(entry -> entry.getAction().equals("ai.request"))
                        .toList();
        assertThat(noted).hasSize(1);
        return noted.getFirst();
    }

    /** How many questions of the test the metric has with this result. */
    private double count(String result) throws UnsupportedEncodingException {
        String scrape =
                mvc.get()
                        .uri("/actuator/prometheus")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + metricsToken)
                        .exchange()
                        .getResponse()
                        .getContentAsString();
        String sample =
                "postfly_ai_requests_total{feature=\"test\",result=\"%s\"} ".formatted(result);
        return scrape.lines()
                .filter(line -> line.startsWith(sample))
                .map(line -> Double.parseDouble(line.substring(sample.length())))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No sample " + sample));
    }
}
