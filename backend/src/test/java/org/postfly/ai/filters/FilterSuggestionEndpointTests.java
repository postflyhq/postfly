package org.postfly.ai.filters;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.postfly.ApiAnswers;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.ai.AiIntegrationTest;
import org.postfly.ai.ModelFake;
import org.postfly.audit.AuditEntry;
import org.postfly.audit.AuditEntryRepository;
import org.postfly.common.Header;
import org.postfly.connections.Connection;
import org.postfly.connections.ConnectionRepository;
import org.postfly.events.Event;
import org.postfly.sources.DedupeMode;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code POST /api/ai/filters/suggest} against the fake of the model: what it sends, which rules it
 * takes, and that it saves nothing. The settings of the tests send no values of a body. Every test
 * asks the model once at most, as the limit of the feature is shared.
 */
@AiIntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class FilterSuggestionEndpointTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    private static final String DESCRIPTION = "Only the pushes to the main branch.";

    /** Values of the webhooks that go nowhere, as the values of a body do not go by default. */
    private static final List<String> VALUES =
            List.of(
                    "refs/heads/main",
                    "refs/heads/feature-Kq47",
                    "acme-corp/secret-project-Zx81",
                    "dana.reyes@corp.test",
                    "48213",
                    "d6fde92930d4715a2b49857d24b940956b26d2d3",
                    "hookshot-Vn3");

    /** Rules that fit the webhooks: the pushes to main. */
    private static final String PUSHES_TO_MAIN =
            """
            {"rules": [
               {"path": null, "header": "X-GitHub-Event", "op": "eq", "value": "push"},
               {"path": "$.ref", "header": null, "op": "eq", "value": "refs/heads/main"},
               {"path": "$.head_commit", "header": null, "op": "exists", "value": null}],
             "explanation": "Pushes to the main branch that have a commit.",
             "unsupported": null}
            """;

    /** A rule that no connection can have: a path with a wildcard. */
    private static final String WITH_A_WILDCARD =
            """
            {"rules": [
               {"path": "$.commits[*].id", "header": null, "op": "exists", "value": true}],
             "explanation": "Pushes with a commit.",
             "unsupported": null}
            """;

    private static final String WILDCARD_PROBLEM =
            "Rule 1: \"path\" must select a single value by property names and list positions,"
                    + " such as $.data.items[0].name. Wildcards, filters, slices and functions"
                    + " are not supported.";

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private AuditEntryRepository entries;

    @Autowired private ConnectionRepository connections;

    private Cookie session;

    private Source source;

    private Event pushToMain;

    private Event pushToAFeature;

    private Event issue;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        ModelFake.server().resetAll();
        session = TestAdmin.setUp(mvc);
        source =
                data.source(
                        "github-suggest",
                        "GitHub",
                        "github",
                        data.json("{}"),
                        null,
                        DedupeMode.NONE,
                        null,
                        true);
        pushToMain = webhook("push", push("refs/heads/main"));
        pushToAFeature = webhook("push", push("refs/heads/feature-Kq47"));
        issue =
                webhook(
                        "issues",
                        """
                        {"action": "opened", "issue": {"number": 48213,
                         "user": {"login": "dana.reyes@corp.test"}},
                         "repository": {"full_name": "acme-corp/secret-project-Zx81"}}
                        """);
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void suggestionHasRulesAndTheirPreviewAndSavesNothing(CapturedOutput output) {
        Connection connection = data.connection(source, data.destination());
        answer(json(PUSHES_TO_MAIN));

        MvcTestResult result = suggest(DESCRIPTION);

        assertThat(result).hasStatusOk();
        JsonNode answer = ApiAnswers.bodyOf(result);
        // As a connection takes them: each rule names its place, and exists goes without a value.
        assertThat(answer.get("filterRules"))
                .isEqualTo(
                        JSON.readTree(
                                """
                                [{"header": "X-GitHub-Event", "op": "eq", "value": "push"},
                                 {"path": "$.ref", "op": "eq", "value": "refs/heads/main"},
                                 {"path": "$.head_commit", "op": "exists"}]
                                """));
        assertThat(answer.get("explanation").stringValue())
                .isEqualTo("Pushes to the main branch that have a commit.");
        assertThat(answer.get("unsupported").isNull()).isTrue();
        JsonNode preview = answer.get("preview");
        assertThat(preview.get("evaluated").intValue()).isEqualTo(3);
        assertThat(preview.get("matched").intValue()).isEqualTo(1);
        assertThat(ids(preview.get("sampleMatchedIds")))
                .containsExactly(pushToMain.getId().toString());
        assertThat(ids(preview.get("sampleUnmatchedIds")))
                .containsExactly(issue.getId().toString(), pushToAFeature.getId().toString());
        assertThat(answer.get("model").stringValue()).isEqualTo("gpt-test-2027-01-01");
        assertThat(answer.get("requests").intValue()).isEqualTo(1);

        // What the disclosure shows is what the provider got.
        JsonNode sent = onlyRequestSent();
        JsonNode messages = sent.get("messages");
        JsonNode disclosure = answer.get("sent");
        assertThat(disclosure).hasSize(1);
        assertThat(disclosure.get(0).get("prompt").stringValue()).isEqualTo("filter-suggestion.v1");
        assertThat(disclosure.get(0).get("system").stringValue())
                .isEqualTo(messages.get(0).get("content").stringValue())
                .isEqualTo(FilterSuggestions.SYSTEM.text());
        String user = messages.get(1).get("content").stringValue();
        assertThat(disclosure.get(0).get("user").stringValue()).isEqualTo(user);
        assertThat(user).contains(DESCRIPTION).contains("\"github\"");
        assertThat(sent.at("/response_format/json_schema/schema"))
                .isEqualTo(JSON.readTree(FilterSuggestions.SCHEMA_JSON));

        // Nothing is saved: the connection has no rules, as before.
        assertThat(connections.findAll()).hasSize(1);
        assertThat(connections.findById(connection.getId()).orElseThrow().getFilterRules())
                .isNull();
        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("ok");
        assertThat(entry.getDetails().get("feature").stringValue()).isEqualTo("filter_suggestion");
        assertThat(entry.getDetails().get("prompt").stringValue())
                .isEqualTo("filter-suggestion.v1");
        assertThat(entry.getDetails().toString())
                .doesNotContain("main branch")
                .doesNotContain("X-GitHub-Event");
        assertThat(output.getAll()).doesNotContain("main branch").doesNotContain("Kq47");
    }

    /**
     * By default the model is told the paths and the types of the bodies, the names of the headers
     * and the types of event, and no value.
     */
    @Test
    void modelIsToldTheShapeOfTheWebhooksAndNoValue() {
        answer(json(PUSHES_TO_MAIN));

        assertThat(suggest(DESCRIPTION)).hasStatusOk();

        String user = onlyRequestSent().at("/messages/1/content").stringValue();
        JsonNode webhooks = block(user, "webhooks");
        assertThat(webhooks.get("webhooks").intValue()).isEqualTo(3);
        assertThat(webhooks.get("eventTypes"))
                .isEqualTo(
                        JSON.readTree(
                                """
                                [{"type": "push", "webhooks": 2},
                                 {"type": "issues", "webhooks": 1}]
                                """));
        assertThat(webhooks.get("headers").findValuesAsString("name"))
                .containsExactly(
                        "Content-Type", "X-GitHub-Event", "X-GitHub-Hook-ID", "User-Agent");
        assertThat(webhooks.get("paths").findValuesAsString("path"))
                .contains("$.ref", "$.head_commit.id", "$.issue.number", "$.repository.full_name");
        assertThat(webhooks.findValues("values")).isEmpty();
        for (String value : VALUES) {
            assertThat(user).as("what went to the model").doesNotContain(value);
        }
        // The header of the signature goes without its name, as every secret one.
        assertThat(user).doesNotContainIgnoringCase("X-Hub-Signature");
    }

    @Test
    void rulesThatCannotBeUsedAreAskedForOnceMoreWithWhatWasWrong() {
        ModelFake.server()
                .stubFor(
                        post(urlPathEqualTo(ModelFake.PATH))
                                .inScenario("again")
                                .whenScenarioStateIs(Scenario.STARTED)
                                .willReturn(json(WITH_A_WILDCARD))
                                .willSetStateTo("told"));
        ModelFake.server()
                .stubFor(
                        post(urlPathEqualTo(ModelFake.PATH))
                                .inScenario("again")
                                .whenScenarioStateIs("told")
                                .willReturn(json(PUSHES_TO_MAIN)));

        MvcTestResult result = suggest(DESCRIPTION);

        assertThat(result).hasStatusOk();
        JsonNode answer = ApiAnswers.bodyOf(result);
        assertThat(answer.get("filterRules")).hasSize(3);
        assertThat(answer.get("requests").intValue()).isEqualTo(2);
        List<String> users = usersSent();
        assertThat(users).hasSize(2);
        assertThat(users.get(0)).doesNotContain("previous_answer");
        assertThat(users.get(1)).contains(WILDCARD_PROBLEM).contains(DESCRIPTION);
        assertThat(block(users.get(1), "previous_answer"))
                .isEqualTo(JSON.readTree(WITH_A_WILDCARD));
        // Both prompts went, and the disclosure shows both.
        JsonNode disclosure = answer.get("sent");
        assertThat(disclosure).hasSize(2);
        assertThat(disclosure.get(0).get("user").stringValue()).isEqualTo(users.get(0));
        assertThat(disclosure.get(1).get("user").stringValue()).isEqualTo(users.get(1));
        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("ok");
        assertThat(entry.getDetails().get("requests").intValue()).isEqualTo(2);
    }

    @Test
    void rulesThatCannotBeUsedTwiceAreRefusedWithWhatWasWrong() {
        answer(json(WITH_A_WILDCARD));

        MvcTestResult result = suggest(DESCRIPTION);

        ApiAnswers.assertError(
                result,
                HttpStatus.BAD_GATEWAY,
                "ai_invalid_answer",
                FilterSuggestions.TOLD_WHY_MESSAGE + " " + WILDCARD_PROBLEM);
        assertThat(usersSent()).hasSize(2);
        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("error");
        assertThat(entry.getDetails().get("aiError").stringValue()).isEqualTo("invalid_answer");
        assertThat(entry.getDetails().get("requests").intValue()).isEqualTo(2);
        assertThat(connections.findAll()).isEmpty();
    }

    /** What filter rules cannot do is said, with no rules, and no preview of them. */
    @Test
    void descriptionThatTheRulesCannotDoIsUnsupported() {
        answer(
                json(
                        """
                        {"rules": [{"path": null, "header": "X-GitHub-Event", "op": "in",
                                    "value": ["push", "issues"]}],
                         "explanation": "",
                         "unsupported": "%s"}
                        """
                                .formatted(
                                        "The rules of a connection are joined by AND. Make two"
                                                + " connections: one for the pushes to main, and"
                                                + " one for every issue.")));

        MvcTestResult result = suggest("The pushes to main, and every issue.");

        assertThat(result).hasStatusOk();
        JsonNode answer = ApiAnswers.bodyOf(result);
        assertThat(answer.get("filterRules")).isEmpty();
        assertThat(answer.get("unsupported").stringValue())
                .startsWith("The rules of a connection are joined by AND.");
        assertThat(answer.get("preview").isNull()).isTrue();
        assertThat(answer.get("requests").intValue()).isEqualTo(1);
    }

    /** What the request names is checked before the model is asked. */
    @Test
    void requestThatCannotBeUsedAsksNothing() {
        ApiAnswers.assertRefused(
                suggest("  "),
                "description",
                "Describe the webhooks that the connection is to deliver, as description.");
        ApiAnswers.assertRefused(
                suggest("x".repeat(FilterSuggestionController.DESCRIPTION_MAX + 1)),
                "description",
                "The description can have up to 1000 characters.");
        ApiAnswers.assertRefused(
                suggest("Only pushes\u0000."),
                "description",
                "The description cannot have control characters, but line breaks and tabs.");
        ApiAnswers.assertRefused(
                send(
                        "{\"sourceId\": \"0192a0d8-0000-7000-8000-000000000000\","
                                + " \"description\": \"Only pushes.\"}"),
                "sourceId",
                "There is no source with this id.");

        assertThat(ModelFake.requests()).isEmpty();
        assertThat(entries.findAll()).noneMatch(entry -> entry.getAction().equals("ai.request"));
    }

    /** A suggestion costs requests to the model, so a key that may only read may not ask. */
    @Test
    void keyThatMayOnlyReadMayNotAsk() {
        String key = TestAdmin.createKey(mvc, session, "read");

        MvcTestResult result =
                mvc.post()
                        .uri("/api/ai/filters/suggest")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(DESCRIPTION))
                        .exchange();

        assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(ApiAnswers.bodyOf(result).at("/error/code").stringValue())
                .isEqualTo("insufficient_scope");
        assertThat(ModelFake.requests()).isEmpty();
        assertThat(onlyEntry().getResult()).isEqualTo("denied");
    }

    private Event webhook(String type, String body) {
        return data.event(
                source,
                "POST",
                List.of(
                        new Header("Content-Type", "application/json"),
                        new Header("X-GitHub-Event", type),
                        new Header("X-GitHub-Hook-ID", "hookshot-Vn3"),
                        new Header("X-Hub-Signature-256", "sha256=" + "ab".repeat(32)),
                        new Header("User-Agent", "GitHub-Hookshot/hookshot-Vn3")),
                body.getBytes(StandardCharsets.UTF_8));
    }

    private static String push(String ref) {
        return """
        {"ref": "%s", "head_commit": {"id": "d6fde92930d4715a2b49857d24b940956b26d2d3",
         "author": {"email": "dana.reyes@corp.test"}},
         "repository": {"full_name": "acme-corp/secret-project-Zx81"}}
        """
                .formatted(ref);
    }

    private MvcTestResult suggest(String description) {
        return send(body(description));
    }

    private String body(String description) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        body.put("sourceId", source.getId().toString());
        body.put("description", description);
        return body.toString();
    }

    private MvcTestResult send(String body) {
        return TestAdmin.signedIn(mvc.post().uri("/api/ai/filters/suggest"), session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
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

    private static List<String> usersSent() {
        return ModelFake.requests().stream()
                .map(request -> JSON.readTree(request.getBodyAsString()))
                .map(request -> request.at("/messages/1/content").stringValue())
                .toList();
    }

    /** The data of a block of the message, by its name. */
    private static JsonNode block(String message, String name) {
        int start = message.indexOf("<<<DATA " + name + " ");
        assertThat(start).as("the block %s", name).isNotNegative();
        int from = message.indexOf('\n', start) + 1;
        int to = message.indexOf("\n<<<END ", from);
        return JSON.readTree(message.substring(from, to));
    }

    private static List<String> ids(JsonNode ids) {
        return ids.valueStream().map(JsonNode::stringValue).toList();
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
}
