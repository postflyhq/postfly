package org.postfly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.postfly.audit.AuditAction;
import org.postfly.audit.AuditEntries;
import org.postfly.audit.AuditEntries.Noted;
import org.postfly.auth.ApiScopes;
import org.postfly.common.Header;
import org.postfly.delivery.AttemptRunner;
import org.postfly.delivery.Delivery;
import org.postfly.delivery.DeliveryRepository;
import org.postfly.mcp.ToolCalls;
import org.postfly.openapi.ServedDocument;
import org.postfly.openapi.ServedDocument.Operation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Whether a secret gets out. Each test fills an instance with a secret of every kind that there is,
 * through the API as someone would, and asks every operation of the API on the way. Then it looks
 * for each secret in what Postfly gave away: in every answer, in the log, in what the database
 * keeps and in what the destinations were sent.
 *
 * <p>A secret is a text that nothing else has in it, so that finding the text is finding the
 * secret. Where one may be is said when it is noted ({@link Secret}), and everywhere else it may
 * not. A place that may have it has to have it: a check that cannot find what is there would also
 * not find what should not be.
 *
 * <p>An operation that the API gets is added to {@link #fill} or {@link #empty}. Until then, {@link
 * #everyOperationOfTheApiIsAskedAndAnswersWhatItIsThereFor} fails.
 *
 * <p>On the way, it notes what the audit log got from every request. A change is noted once, and so
 * is a refusal of somebody whom Postfly knows. The audit log keeps none of the secrets.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class SecretSweepTests {

    /**
     * The operations that do their work only while the AI features are on, which they are not here.
     * They are asked and refused, and AiTestEndpointTests and AiSecretsTests ask them where the
     * features are on.
     */
    private static final Set<String> WITH_THE_AI_FEATURES_ON =
            Set.of("testAiConnection", "suggestFilterRules", "explainDeliveryFailure");

    private static final String PASSWORD = "sweep-password-Vy4nQ8sK2mXw";
    private static final String WRONG_PASSWORD = "sweep-wrong-password-Jd7hT1bN5cRz";

    /** In the form of a key, so that it is looked for like one. */
    private static final String NO_SUCH_KEY = "pf_sweepNoSuchKeyQ2wE4rT6yU8iO0pA1sD3fG5hJ7kL9";

    private static final String SOURCE_SECRET = "sweep-source-secret-Lp3gF6vD9aHq";
    private static final String NEXT_SOURCE_SECRET = "sweep-next-source-secret-Wm2kS8xB4tYe";
    private static final String REFUSED_SOURCE_SECRET = "sweep-refused-source-secret-Zc5jR7nU1oIg";
    private static final String FORGERS_SECRET = "sweep-forgers-secret-Bn8vC4xZ1lKj";
    private static final String OWN_HEADER_SOURCE_SECRET = "sweep-own-header-secret-Ub4nM7cX2zLq";

    /** A name that no list of headers has. The source says that its signature is in it. */
    private static final String OWN_SIGNATURE_HEADER = "X-Sweep-Signature";

    private static final String URL_TOKEN_A = "sweep-url-token-a-Hg6fD3sA9pOi";
    private static final String TOKEN_A = "sweep-token-a-Qa1wS2eD3rF4";
    private static final String NEXT_TOKEN_A = "sweep-next-token-a-Tg5yH6uJ7iK8";
    private static final String REFUSED_TOKEN_A = "sweep-refused-token-a-Ol9pM0nB8vC7";
    private static final String SIGNING_SECRET_A = "sweep-signing-secret-a-Xz6aS5dF4gH3";
    private static final String NEXT_SIGNING_SECRET_A = "sweep-next-signing-secret-a-Jk2lP1oI9uY8";
    private static final String TOKEN_B = "sweep-token-b-Tr7eW6qA5sD4";
    private static final String SIGNING_SECRET_B = "sweep-signing-secret-b-Fg3hJ2kL1zX0";

    private static final String SENDER_TOKEN = "sweep-sender-token-Cv9bN8mQ7wE6";
    private static final String SENDER_COOKIE = "sweep-sender-cookie-Rt5yU4iO3pA2";
    private static final String BODY_TEXT = "sweep-body-text-Sd1fG2hJ3kL4";
    private static final String ANSWER_COOKIE = "sweep-answer-cookie-Zx5cV6bN7mQ8";
    private static final String ANSWER_TEXT = "sweep-answer-text-We9rT0yU1iO2";
    private static final String ACK_MESSAGE = "sweep-ack-message-Pl8kM7nJ6bH5";

    private static final String MCP = "/mcp";

    private static final String A = "/a/";
    private static final String B = "/b/";

    private static final JsonMapper JSON = JsonMapper.shared();

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private JdbcClient jdbc;

    @Autowired private DeliveryRepository deliveries;

    @Autowired private AttemptRunner runner;

    @Autowired private ToolCalls calls;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlers;

    @Value("${postfly.encryption-key}")
    private String encryptionKey;

    @Value("${POSTFLY_METRICS_TOKEN}")
    private String metricsToken;

    private final StubDestination stub = new StubDestination();
    private final List<Exchange> exchanges = new ArrayList<>();
    private final List<Secret> secrets = new ArrayList<>();
    private final Set<Integer> meantToBeRefused = new HashSet<>();
    private AuditEntries audit;

    private JsonNode document;
    private Cookie session;
    private String key;
    private String keyId;
    private String slug;
    private String sourceId;
    private String otherSourceId;
    private String ownHeaderSourceId;
    private String ownHeaderSlug;
    private String ownHeaderEventId;
    private String destinationA;
    private String destinationB;
    private String connectionToA;
    private String eventId;
    private String agent;
    private String agentId;

    /** The calls of the tools of the MCP server, by the number of their exchange. */
    private final Map<Integer, ToolCall> toolCalls = new HashMap<>();

    @BeforeEach
    @AfterEach
    void startOver() {
        data.deleteEverything();
        audit = new AuditEntries(jdbc);
    }

    @AfterEach
    void closeTheStub() {
        stub.close();
    }

    // What was noted on the way

    private enum Part {
        HEADERS,
        BODY
    }

    /**
     * A request that the test sent to Postfly, what Postfly answered, and the entries that the
     * audit log got on the way.
     */
    private record Exchange(
            int number,
            String method,
            String path,
            int status,
            String headers,
            String body,
            List<Noted> noted) {

        String part(Part part) {
            return part == Part.HEADERS ? headers : body;
        }

        JsonNode json() {
            return JSON.readTree(body);
        }

        String line() {
            return "request %d, %s %s (%d)".formatted(number, method, path, status);
        }
    }

    /**
     * A call of a tool of the MCP server: the tool, the key that called it, and what the audit log
     * is to note of it, each entry as its action and its result.
     */
    private record ToolCall(String tool, String keyId, List<String> noted) {}

    /**
     * A text that must not get out, and the places that have it because they are there for it. Any
     * other place that has it is a leak.
     */
    private static final class Secret {

        private final String what;
        private final String value;

        /** The answers that show it, by the number of their exchange, and the part that does. */
        private final Map<Integer, Part> shownBy = new HashMap<>();

        /** Whether any answer may have it, because it is no secret to the admin. */
        private boolean forTheAdmin;

        /** Whether the database keeps it as it is, because Postfly has to have it back. */
        private boolean stored;

        /** The destinations that are sent it, by the start of their path. */
        private final Set<String> sentTo = new HashSet<>();

        Secret(String what, String value) {
            this.what = what;
            this.value = value;
        }

        Secret shownBy(Exchange exchange, Part part) {
            shownBy.put(exchange.number(), part);
            return this;
        }

        Secret forTheAdmin() {
            this.forTheAdmin = true;
            return this;
        }

        Secret stored() {
            this.stored = true;
            return this;
        }

        Secret sentTo(String... destinations) {
            sentTo.addAll(List.of(destinations));
            return this;
        }
    }

    private Secret secret(String what, String value) {
        assertThat(value).as(what).hasSizeGreaterThan(15);
        for (Secret other : secrets) {
            assertThat(other.value.contains(value) || value.contains(other.value))
                    .as("%s and %s can be told apart", what, other.what)
                    .isFalse();
        }
        Secret secret = new Secret(what, value);
        secrets.add(secret);
        return secret;
    }

    // What someone does with an instance

    /**
     * Everything up to the point where the instance is full: an admin, keys, sources, destinations,
     * connections, a webhook that went through, and deliveries that failed and were sent again.
     */
    private void fill() {
        secret("the key that the secrets are encrypted with", encryptionKey);
        secret("the token that the metrics are read with", metricsToken);
        secret("the password of the admin", PASSWORD);
        secret("a password that someone guessed", WRONG_PASSWORD);

        // The web app opens, the instance is set up, and the admin signs in once more.
        nobody(mvc.get().uri("/api/auth/session"));
        Exchange setup = nobody(json(mvc.post().uri("/api/auth/setup"), emailAnd(PASSWORD)));
        String firstToken = sessionTokenOf(setup);
        secret("the token of the session that the setup started", firstToken)
                .shownBy(setup, Part.HEADERS);
        secret("the hash of that token", sha256(firstToken)).stored();
        refused(401, nobody(json(mvc.post().uri("/api/auth/login"), emailAnd(WRONG_PASSWORD))));
        Exchange login = nobody(json(mvc.post().uri("/api/auth/login"), emailAnd(PASSWORD)));
        session = new Cookie("postfly_session", sessionTokenOf(login));
        secret("the token of the session that the sign-in started", session.getValue())
                .shownBy(login, Part.HEADERS);
        secret("the hash of the password", passwordHash()).stored();
        document = admin(mvc.get().uri(ServedDocument.URL)).json();
        admin(mvc.get().uri("/api/auth/session"));

        // Keys: one that stays, one that is revoked, and one that never was.
        Exchange created = admin(json(mvc.post().uri("/api/api-keys"), "{\"name\": \"deploy\"}"));
        key = created.json().get("key").asString();
        keyId = idOf(created);
        secret("an API key", key).shownBy(created, Part.BODY);
        secret("the hash of the API key", sha256(key)).stored();
        Exchange old = admin(json(mvc.post().uri("/api/api-keys"), "{\"name\": \"old\"}"));
        String revoked = old.json().get("key").asString();
        secret("an API key that is revoked", revoked).shownBy(old, Part.BODY);
        admin(mvc.delete().uri("/api/api-keys/" + idOf(old)));
        admin(mvc.get().uri("/api/api-keys"));
        secret("an API key that never was", NO_SUCH_KEY);
        withKey(mvc.get().uri("/api/sources"), key);
        refused(401, withKey(mvc.get().uri("/api/sources"), revoked));
        refused(401, withKey(mvc.get().uri("/api/sources"), NO_SUCH_KEY));
        refused(403, withKey(mvc.get().uri("/api/api-keys"), key));

        // Sources: one with a secret that is entered and then replaced, one whose secret is made.
        secret("the secret that a source was created with", SOURCE_SECRET);
        secret("the secret that the source was given later", NEXT_SOURCE_SECRET);
        secret("a secret that a source did not take", REFUSED_SOURCE_SECRET);
        Exchange source = admin(json(mvc.post().uri("/api/sources"), github(SOURCE_SECRET)));
        sourceId = idOf(source);
        slug = source.json().get("slug").asString();
        secret("the slug of the source, which is the address of its webhooks", slug)
                .forTheAdmin()
                .stored();
        refused(
                400,
                admin(json(mvc.post().uri("/api/sources"), github(REFUSED_SOURCE_SECRET + " "))));
        admin(
                json(
                        mvc.patch().uri("/api/sources/" + sourceId),
                        "{\"name\": \"Shop\", \"secret\": \"%s\"}".formatted(NEXT_SOURCE_SECRET)));
        Exchange other =
                admin(
                        json(
                                mvc.post().uri("/api/sources"),
                                "{\"name\": \"Payments\", \"verifier\": \"stripe\"}"));
        otherSourceId = idOf(other);
        Exchange rotated =
                admin(mvc.post().uri("/api/sources/" + otherSourceId + "/rotate-secret"));
        secret("the secret that Postfly made for a source", rotated.json().get("secret").asString())
                .shownBy(rotated, Part.BODY);
        // One that checks its signature in a header of a name that only its options have.
        secret(
                "the secret of the source with a signature header of its own",
                OWN_HEADER_SOURCE_SECRET);
        Exchange own =
                admin(json(mvc.post().uri("/api/sources"), ownHeader(OWN_HEADER_SOURCE_SECRET)));
        ownHeaderSourceId = idOf(own);
        ownHeaderSlug = own.json().get("slug").asString();
        secret("the slug of that source", ownHeaderSlug).forTheAdmin().stored();
        admin(mvc.get().uri("/api/sources"));
        // The key may only read.
        refused(
                403,
                withKey(
                        json(mvc.patch().uri("/api/sources/" + sourceId), "{\"name\": \"Mine\"}"),
                        key));
        admin(mvc.get().uri("/api/sources/" + sourceId));
        admin(mvc.get().uri("/api/sources/" + otherSourceId));
        admin(mvc.get().uri("/api/sources/" + ownHeaderSourceId));

        // Destinations: A has its token and its signing secret replaced, B keeps what it got.
        secret("the token in the URL of destination A", URL_TOKEN_A)
                .forTheAdmin()
                .stored()
                .sentTo(A);
        secret("the token that destination A was created with", TOKEN_A);
        secret("the token that destination A was given later", NEXT_TOKEN_A).sentTo(A);
        secret("a token that destination A did not take", REFUSED_TOKEN_A);
        secret("the signing secret that destination A was created with", SIGNING_SECRET_A);
        secret("the signing secret that destination A was given later", NEXT_SIGNING_SECRET_A);
        secret("the token of destination B", TOKEN_B).sentTo(B);
        secret("the signing secret of destination B", SIGNING_SECRET_B);
        secret("the cookie in the answers of the destinations", ANSWER_COOKIE).stored();
        Secret answerText = secret("the text of the answers of the destinations", ANSWER_TEXT);
        answerText.stored();
        Exchange a =
                admin(
                        json(
                                mvc.post().uri("/api/destinations"),
                                destination("A", A + URL_TOKEN_A, TOKEN_A, SIGNING_SECRET_A)));
        destinationA = idOf(a);
        Exchange b =
                admin(
                        json(
                                mvc.post().uri("/api/destinations"),
                                destination("B", B + "hooks", TOKEN_B, SIGNING_SECRET_B)));
        destinationB = idOf(b);
        admin(
                json(
                        mvc.patch().uri("/api/destinations/" + destinationA),
                        """
                        {"headers": {"X-Api-Key": "%s"}, "signingSecret": "%s"}
                        """
                                .formatted(NEXT_TOKEN_A, NEXT_SIGNING_SECRET_A)));
        refused(
                400,
                admin(
                        json(
                                mvc.patch().uri("/api/destinations/" + destinationA),
                                "{\"headers\": {\"X-Api-Key\": \"%s\\nX-Other: 1\"}}"
                                        .formatted(REFUSED_TOKEN_A))));
        admin(mvc.get().uri("/api/destinations"));
        admin(mvc.get().uri("/api/destinations/" + destinationA));
        admin(mvc.post().uri("/api/destinations/" + destinationA + "/pause"));
        admin(mvc.post().uri("/api/destinations/" + destinationA + "/resume"));
        stub.answer(answered(200));
        answerText.shownBy(
                admin(mvc.post().uri("/api/destinations/" + destinationA + "/test")), Part.BODY);

        // Connections, each with one attempt, so that a delivery fails at once.
        connectionToA = idOf(admin(json(mvc.post().uri("/api/connections"), to(destinationA))));
        admin(json(mvc.post().uri("/api/connections"), to(destinationB)));
        admin(mvc.get().uri("/api/connections"));
        admin(mvc.get().uri("/api/connections?source=" + sourceId));
        admin(mvc.get().uri("/api/connections/" + connectionToA));
        admin(
                json(
                        mvc.patch().uri("/api/connections/" + connectionToA),
                        "{\"name\": \"Shop to A\"}"));

        // A webhook that a forger sent, and one of the sender, with what a sender has on it.
        byte[] webhook = "{\"zen\": \"%s\"}".formatted(BODY_TEXT).getBytes(StandardCharsets.UTF_8);
        String forged = "sha256=" + ApiAnswers.hmacSha256(FORGERS_SECRET, webhook);
        String signature = "sha256=" + ApiAnswers.hmacSha256(NEXT_SOURCE_SECRET, webhook);
        secret("the secret that a forger guessed", FORGERS_SECRET);
        secret("the signature of a forger", forged);
        secret("the signature of a webhook", signature).stored().sentTo(A, B);
        secret("the token that a webhook came with", SENDER_TOKEN).stored().sentTo(A, B);
        // A cookie is for the one that it was sent to, so it is kept and not passed on.
        secret("the cookie that a webhook came with", SENDER_COOKIE).stored();
        Secret bodyText = secret("the text in the body of a webhook", BODY_TEXT);
        bodyText.stored().sentTo(A, B);
        refused(401, ask(webhook(webhook, forged)));
        eventId = ask(webhook(webhook, signature)).json().get("id").asString();
        // What filter rules make of the webhooks of the source: counts and ids, and nothing that
        // a webhook brought.
        admin(
                json(
                        mvc.post().uri("/api/connections/test-filter"),
                        """
                        {"sourceId": "%s", "filterRules": [{"path": "$.zen", "op": "exists"}]}
                        """
                                .formatted(sourceId)));

        // One for the source with a header of its own. It goes to no destination.
        String ownSignature = ApiAnswers.hmacSha256(OWN_HEADER_SOURCE_SECRET, webhook);
        secret("the signature of a webhook in the header that its source names", ownSignature)
                .stored();
        Exchange ownEvent =
                ask(
                        mvc.post()
                                .uri("/in/" + ownHeaderSlug)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(webhook)
                                .header(OWN_SIGNATURE_HEADER, ownSignature));
        ownHeaderEventId = ownEvent.json().get("id").asString();

        // Both deliveries fail. One is retried by itself, the other with all that failed.
        stub.answer(answered(500), answered(500));
        deliverWhatIsDue();
        Exchange failed = admin(mvc.get().uri("/api/events/" + eventId));
        answerText.shownBy(failed, Part.BODY);
        // Why one of them failed, in the words of Postfly and none of the destination.
        admin(mvc.get().uri("/api/deliveries/" + deliveryTo(destinationA, failed) + "/diagnosis"));
        admin(mvc.get().uri("/api/deliveries/failed"));
        stub.answer(answered(200), answered(200));
        admin(mvc.post().uri("/api/deliveries/" + deliveryTo(destinationA, failed) + "/retry"));
        admin(
                json(
                        mvc.post().uri("/api/deliveries/bulk-retry"),
                        "{\"destinationId\": \"%s\"}".formatted(destinationB)));
        deliverWhatIsDue();
        stub.answer(answered(200), answered(200));
        admin(mvc.post().uri("/api/events/" + eventId + "/replay"));
        deliverWhatIsDue();

        // Destination A acknowledges later, for one replay. The token of its attempt is sent to A
        // alone, and what its acknowledgement says came from outside, as an answer does.
        admin(json(mvc.patch().uri("/api/destinations/" + destinationA), "{\"asyncAck\": true}"));
        stub.answer(answered(202), answered(202));
        admin(mvc.post().uri("/api/events/" + eventId + "/replay"));
        deliverWhatIsDue();
        StubDestination.Request sentToA =
                stub.requests().stream()
                        .filter(request -> request.target().startsWith(A))
                        .toList()
                        .getLast();
        String ackToken = sentToA.header("Postfly-Ack-Token");
        secret("the token with which a destination acknowledges an attempt", ackToken).sentTo(A);
        secret("the hash of that token", sha256(ackToken)).stored();
        refused(
                401,
                ask(
                        json(
                                mvc.post().uri("/ack/" + sentToA.header("Postfly-Delivery-Id")),
                                "{\"status\": \"succeeded\"}")));
        ask(
                json(
                                mvc.post().uri("/ack/" + sentToA.header("Postfly-Delivery-Id")),
                                "{\"status\": \"succeeded\", \"message\": \"%s\"}"
                                        .formatted(ACK_MESSAGE))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ackToken));
        admin(json(mvc.patch().uri("/api/destinations/" + destinationA), "{\"asyncAck\": false}"));

        // What the web app shows of all this.
        answerText.shownBy(admin(mvc.get().uri("/api/events/" + eventId)), Part.BODY);
        bodyText.shownBy(admin(mvc.get().uri("/api/events/" + eventId + "/body")), Part.BODY);
        admin(mvc.get().uri("/api/events"));
        admin(mvc.get().uri("/api/events?source=" + sourceId + "&state=SUCCEEDED&limit=1"));
        admin(mvc.get().uri("/api/events?q={q}", "Bearer " + SENDER_TOKEN));
        admin(mvc.get().uri("/api/events?q={q}", ownSignature));
        admin(mvc.get().uri("/api/stats"));
        admin(mvc.get().uri("/api/stats/activity?period=7d&timeZone=Europe/Berlin"));
        admin(mvc.get().uri("/api/instance"));
        admin(mvc.get().uri("/api/ai/status"));
        // The AI features are off here: AiSecretsTests sends to the model where they are on.
        refused(409, admin(mvc.post().uri("/api/ai/test")));
        refused(
                409,
                admin(
                        json(
                                mvc.post().uri("/api/ai/filters/suggest"),
                                """
                                {"sourceId": "%s", "description": "Only the pushes to main."}
                                """
                                        .formatted(sourceId))));
        refused(
                409,
                admin(
                        mvc.post()
                                .uri(
                                        "/api/deliveries/"
                                                + deliveryTo(destinationA, failed)
                                                + "/explain")));
        admin(mvc.get().uri("/api/audit-log"));
        admin(mvc.get().uri("/api/audit-log?event=" + eventId));
        withKey(mvc.get().uri("/api/audit-log?result=denied&limit=1"), key);
        answerText.shownBy(withKey(mvc.get().uri("/api/events/" + eventId), key), Part.BODY);
        admin(mvc.get().uri("/api/events/" + ownHeaderEventId));
        withKey(mvc.get().uri("/api/events/" + ownHeaderEventId), key);

        // An agent, with a key that may read and write, calls every tool of the MCP server. What
        // came from outside Postfly is in its answers, under untrustedPayload.
        Exchange agentKey =
                admin(
                        json(
                                mvc.post().uri("/api/api-keys"),
                                "{\"name\": \"agent\", \"scopes\": [\"read\", \"write\"]}"));
        agent = agentKey.json().get("key").asString();
        agentId = idOf(agentKey);
        secret("the API key of an agent", agent).shownBy(agentKey, Part.BODY);
        secret("the hash of the key of the agent", sha256(agent)).stored();
        tool(agent, "get_overview", "{}");
        tool(agent, "search_events", "{\"sourceId\": \"%s\"}".formatted(sourceId));
        Exchange event = tool(agent, "get_event", "{\"eventId\": \"%s\"}".formatted(eventId));
        bodyText.shownBy(event, Part.BODY);
        answerText.shownBy(event, Part.BODY);
        tool(agent, "get_stats", "{\"period\": \"7d\", \"timeZone\": \"Europe/Berlin\"}");
        tool(
                agent,
                "test_filter",
                """
                {"sourceId": "%s", "filterRules": [{"path": "$.zen", "op": "exists"}]}
                """
                        .formatted(sourceId));
        String toA = "{\"destinationId\": \"%s\"}".formatted(destinationA);
        String toB = "{\"destinationId\": \"%s\"}".formatted(destinationB);
        tool(agent, "pause_destination", toA, "destination.pause ok");
        tool(agent, "resume_destination", toA, "destination.resume ok");
        // The key may only read.
        tool(key, "pause_destination", toA);
        // The deliveries of a replay fail, and the agent looks into them and retries them.
        tool(agent, "replay_event", "{\"eventId\": \"%s\"}".formatted(eventId), "event.replay ok");
        stub.answer(answered(500), answered(500));
        deliverWhatIsDue();
        Exchange failedAtA = tool(agent, "list_failed_deliveries", toA);
        String delivery =
                "{\"deliveryId\": \"%s\"}"
                        .formatted(
                                structured(failedAtA)
                                        .at("/byDestination/0/latest/0/id")
                                        .asString());
        answerText.shownBy(tool(agent, "get_delivery", delivery), Part.BODY);
        answerText.shownBy(tool(agent, "explain_failure", delivery), Part.BODY);
        tool(agent, "retry_delivery", delivery, "delivery.retry ok");
        Exchange dryRun = tool(agent, "bulk_retry", toB);
        String token = structured(dryRun).get("confirmationToken").asString();
        secret("a token that confirmed a bulk retry", token).shownBy(dryRun, Part.BODY);
        secret("the hash of that token, which goes when it is used", sha256(token));
        Exchange unconfirmed = tool(agent, "bulk_retry", toB);
        String left = structured(unconfirmed).get("confirmationToken").asString();
        secret("a token of a dry run that nobody confirmed", left).shownBy(unconfirmed, Part.BODY);
        secret("the hash of that token", sha256(left)).stored();
        String confirmation =
                "{\"destinationId\": \"%s\", \"confirmationToken\": \"%s\"}"
                        .formatted(destinationB, token);
        tool(agent, "bulk_retry", confirmation, "delivery.bulk_retry ok");
        tool(agent, "bulk_retry", confirmation);
        // What the agent makes, with no secret: the web UI sets those.
        String agentsSource =
                structured(
                                tool(
                                        agent,
                                        "create_source",
                                        "{\"name\": \"Agent's\", \"verifier\": \"github\"}",
                                        "source.create ok"))
                        .get("id")
                        .asString();
        String agentsDestination =
                structured(
                                tool(
                                        agent,
                                        "create_destination",
                                        "{\"name\": \"C\", \"url\": \"%s\"}"
                                                .formatted(stub.url("/c/hooks")),
                                        "destination.create ok"))
                        .get("id")
                        .asString();
        String agentsConnection =
                structured(
                                tool(
                                        agent,
                                        "create_connection",
                                        "{\"sourceId\": \"%s\", \"destinationId\": \"%s\"}"
                                                .formatted(agentsSource, agentsDestination),
                                        "connection.create ok"))
                        .get("id")
                        .asString();
        tool(
                agent,
                "update_connection_filters",
                """
                {"connectionId": "%s", "filterRules": [{"header": "X-GitHub-Event", "op": "exists"}]}
                """
                        .formatted(agentsConnection),
                "connection.update ok");

        // What a scraper reads of all this.
        ask(
                mvc.get()
                        .uri("/actuator/prometheus")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + metricsToken));
        checkThatTheRestWasTaken();
    }

    /** The way back: everything is deleted, and the admin signs out. */
    private void empty() {
        admin(mvc.delete().uri("/api/connections/" + connectionToA));
        admin(mvc.delete().uri("/api/destinations/" + destinationA));
        admin(mvc.delete().uri("/api/sources/" + otherSourceId));
        admin(mvc.delete().uri("/api/sources/" + ownHeaderSourceId));
        // The events of the source and its connection to B go with it.
        admin(mvc.delete().uri("/api/sources/" + sourceId));
        admin(mvc.delete().uri("/api/destinations/" + destinationB));
        admin(mvc.post().uri("/api/auth/logout"));
        refused(401, admin(mvc.get().uri("/api/sources")));
        checkThatTheRestWasTaken();
    }

    /**
     * A request that is there to be refused. If it were taken, what follows would not be what the
     * test says it is.
     */
    private void refused(int status, Exchange exchange) {
        assertThat(exchange.status()).as(exchange.line()).isEqualTo(status);
        meantToBeRefused.add(exchange.number());
    }

    private void checkThatTheRestWasTaken() {
        for (Exchange exchange : exchanges) {
            if (!meantToBeRefused.contains(exchange.number())) {
                assertThat(exchange.status() / 100).as(exchange.line()).isEqualTo(2);
            }
        }
    }

    // The checks

    @Test
    void everyOperationOfTheApiIsAskedAndAnswersWhatItIsThereFor() {
        fill();
        empty();

        Set<String> asked = new TreeSet<>();
        Set<String> answered = new TreeSet<>();
        for (Exchange exchange : exchanges) {
            operationOf(exchange).ifPresent(operation -> asked.add(operation.id()));
            if (exchange.status() / 100 == 2) {
                operationOf(exchange).ifPresent(operation -> answered.add(operation.id()));
            }
        }
        Set<String> all = new TreeSet<>();
        ServedDocument.operationsOf(document).forEach(operation -> all.add(operation.id()));

        assertThat(asked).isEqualTo(all);
        all.removeAll(WITH_THE_AI_FEATURES_ON);
        assertThat(answered).isEqualTo(all);
        assertThat(all).hasSizeGreaterThan(30);
    }

    /**
     * Every request that changes something and is done is noted once, by whom it was done and with
     * the action of its handler. A refusal is noted once when Postfly knows who was refused, and so
     * is a sign-in that failed. Nothing else is noted.
     */
    @Test
    void auditLogNotesEveryChangeOnceAndEveryRefusalOfSomebodyItKnows() {
        fill();
        empty();

        String admin = jdbc.sql("SELECT id::text FROM users").query(String.class).single();
        Set<String> changes = new TreeSet<>();
        Set<String> noted = new TreeSet<>();
        List<String> problems = new ArrayList<>();
        for (Exchange exchange : exchanges) {
            ToolCall call = toolCalls.get(exchange.number());
            if (call != null) {
                List<String> entries =
                        exchange.noted().stream()
                                .map(entry -> entry.action() + " " + entry.result())
                                .toList();
                if (!entries.equals(call.noted())) {
                    problems.add(
                            "%s, a call of %s, is noted as %s, not as %s"
                                    .formatted(
                                            exchange.line(), call.tool(), entries, call.noted()));
                }
                for (Noted entry : exchange.noted()) {
                    if (!entry.actorType().equals("mcp")
                            || !Objects.equals(entry.actorId(), call.keyId())) {
                        problems.add(
                                "%s is noted as done by %s"
                                        .formatted(exchange.line(), entry.row()));
                    }
                }
                continue;
            }
            Optional<Operation> operation = operationOf(exchange);
            boolean changing =
                    operation.isPresent()
                            && !exchange.method().equals("GET")
                            && !ApiScopes.READS_BY_POST.contains(operation.get().path());
            boolean done = exchange.status() / 100 == 2;
            boolean signInFailed =
                    exchange.path().equals("/api/auth/login") && exchange.status() == 401;
            String expected;
            if (changing && done) {
                expected = "ok";
            } else if (exchange.status() == 403 || signInFailed) {
                expected = "denied";
            } else {
                expected = null;
            }
            if (changing) {
                changes.add(operation.get().id());
            }
            if (expected == null) {
                if (!exchange.noted().isEmpty()) {
                    problems.add("%s is noted: %s".formatted(exchange.line(), exchange.noted()));
                }
                continue;
            }
            if (exchange.noted().size() != 1) {
                problems.add(
                        "%s is noted %d times: %s"
                                .formatted(
                                        exchange.line(),
                                        exchange.noted().size(),
                                        exchange.noted()));
                continue;
            }
            Noted entry = exchange.noted().getFirst();
            String action = AuditEntries.actionOf(handlers, operation.orElseThrow().id());
            if (!entry.result().equals(expected) || !entry.action().equals(action)) {
                problems.add(
                        "%s is noted as %s %s, not as %s %s"
                                .formatted(
                                        exchange.line(),
                                        entry.action(),
                                        entry.result(),
                                        action,
                                        expected));
            }
            // The refusals are of the key, everything else is of the admin.
            boolean ofTheKey = exchange.status() == 403;
            if (!entry.actorType().equals(ofTheKey ? "api_key" : "user")
                    || !Objects.equals(entry.actorId(), ofTheKey ? keyId : admin)) {
                problems.add("%s is noted as done by %s".formatted(exchange.line(), entry.row()));
            }
            if (expected.equals("ok")) {
                noted.add(operation.get().id());
            }
        }

        assertThat(problems).isEmpty();
        changes.removeAll(WITH_THE_AI_FEATURES_ON);
        assertThat(noted).as("the changes that are noted").isEqualTo(changes);
        assertThat(changes).hasSizeGreaterThan(20);
    }

    /**
     * What the details of an entry have is what the guide to the API says that they have: for a
     * change, the names in the row of its action, and for a refusal, the operation and the scope.
     */
    @Test
    void detailsOfAnEntryAreTheOnesThatTheGuideHasForItsAction() {
        assumeTrue(ApiGuide.read().isPresent(), "docs/api.md is not next to the backend folder");
        Map<String, Set<String>> inTheGuide = new TreeMap<>();
        ApiGuide.read()
                .orElseThrow()
                .meanings("### Actions")
                .forEach((action, details) -> inTheGuide.put(action, ApiGuide.literals(details)));
        fill();
        empty();

        Map<String, Set<String>> seen = new TreeMap<>();
        for (Exchange exchange : exchanges) {
            for (Noted entry : exchange.noted()) {
                Set<String> names = new TreeSet<>(entry.details().propertyNames());
                // The row of a call of a tool has what a refused call has too.
                boolean whatever =
                        entry.result().equals("ok")
                                || entry.action().equals(AuditAction.MCP_TOOL_CALL.value());
                Set<String> said =
                        whatever ? inTheGuide.get(entry.action()) : Set.of("operation", "scope");
                assertThat(said).as(entry.row()).isNotNull().containsAll(names);
                if (whatever) {
                    seen.computeIfAbsent(entry.action(), action -> new TreeSet<>()).addAll(names);
                }
            }
        }

        // A request that only reads is noted when it is refused, and never as done.
        inTheGuide.remove(AuditAction.READ.value());
        // A question to the model is asked only while the AI features are on, which they are not
        // here: AiRequestsTests holds its details to the guide.
        inTheGuide.remove(AuditAction.AI_REQUEST.value());
        assertThat(seen).as("the details of each change").isEqualTo(inTheGuide);
    }

    @Test
    void everyToolOfTheMcpServerIsCalledAndAnswersWhatItIsThereFor() {
        fill();

        Set<String> answered = new TreeSet<>();
        toolCalls.forEach((number, call) -> {
            JsonNode result = exchanges.get(number).json().get("result");
            if (!(result.has("isError") && result.get("isError").asBoolean())) {
                answered.add(call.tool());
            }
        });
        Set<String> all = new TreeSet<>();
        calls.all().forEach(tool -> all.add(tool.spec().name()));

        assertThat(answered).isEqualTo(all);
        assertThat(all).hasSizeGreaterThan(15);
    }

    /**
     * What came from outside Postfly, the body and the headers of a webhook and what a destination
     * answered, is in the answer of a tool under untrustedPayload alone, which tells an agent to
     * read it as data. The summary and the rest of the result have none of it.
     */
    @Test
    void whatCameFromOutsideIsInTheAnswerOfAToolAsAnUntrustedPayloadAlone() {
        fill();

        List<String> outside = List.of(BODY_TEXT, ANSWER_TEXT, ACK_MESSAGE, "sweep-delivery-1");
        Set<String> inAPayload = new TreeSet<>();
        for (Map.Entry<Integer, ToolCall> call : toolCalls.entrySet()) {
            Exchange exchange = exchanges.get(call.getKey());
            JsonNode result = exchange.json().get("result");
            JsonNode content = result.get("content");
            String summary = content.get(0).get("text").asString();
            JsonNode rest = result.get("structuredContent").deepCopy();
            String payloads = payloadsTakenOut(rest);
            for (String text : outside) {
                assertThat(summary).as("the summary of %s", exchange.line()).doesNotContain(text);
                assertThat(rest.toString())
                        .as("the result of %s", exchange.line())
                        .doesNotContain(text);
                if (payloads.contains(text)) {
                    inAPayload.add(text);
                }
            }
            if (content.size() > 1) {
                assertThat(JSON.readTree(content.get(1).get("text").asString()))
                        .as("the text of the result of %s is the result", exchange.line())
                        .isEqualTo(result.get("structuredContent"));
            }
        }

        assertThat(inAPayload).containsExactlyInAnyOrderElementsOf(outside);
    }

    /** Takes every {@code untrustedPayload} out of the node, and gives what they had, as text. */
    private static String payloadsTakenOut(JsonNode node) {
        StringBuilder taken = new StringBuilder();
        if (node instanceof ObjectNode object) {
            JsonNode payload = object.remove("untrustedPayload");
            if (payload != null) {
                taken.append(payload).append('\n');
            }
        }
        for (JsonNode child : node) {
            taken.append(payloadsTakenOut(child));
        }
        return taken.toString();
    }

    /**
     * The audit log keeps ids, counts and names. No secret goes there, and nothing of a webhook.
     */
    @Test
    void auditLogKeepsNoSecret() {
        fill();
        empty();

        String kept =
                String.join(
                        "\n",
                        jdbc.sql("SELECT row_to_json(a)::text FROM audit_log a")
                                .query(String.class)
                                .list());

        assertThat(kept.lines()).hasSizeGreaterThan(30);
        for (Secret secret : secrets) {
            assertThat(kept).as(secret.what).doesNotContain(secret.value, hex(secret.value));
        }
        assertThat(kept).as("the headers of the webhook").doesNotContain("sweep-delivery-1");
    }

    @Test
    void noAnswerHasASecretButTheOneToTheRequestThatMadeIt() {
        fill();
        empty();

        List<String> problems = new ArrayList<>();
        for (Exchange exchange : exchanges) {
            for (Secret secret : secrets) {
                for (Part part : Part.values()) {
                    boolean has = exchange.part(part).contains(secret.value);
                    boolean may = secret.shownBy.get(exchange.number()) == part;
                    if (has && !may && !secret.forTheAdmin) {
                        problems.add(
                                "%s is in the %s of the answer to %s"
                                        .formatted(secret.what, part, exchange.line()));
                    }
                    if (!has && may) {
                        problems.add(
                                "%s is not in the %s of the answer to %s, which is there for it"
                                        .formatted(secret.what, part, exchange.line()));
                    }
                }
            }
        }

        assertThat(problems).isEmpty();
        assertThat(exchanges).hasSizeGreaterThan(50);
        assertThat(secrets).hasSizeGreaterThan(30);
    }

    /** That the answers did have something to hide, and say so instead. */
    @Test
    void answersNameWhatTheyDoNotShow() {
        fill();

        JsonNode source = admin(mvc.get().uri("/api/sources/" + sourceId)).json();
        assertThat(source.get("secretSet").asBoolean()).isTrue();
        assertThat(source.get("secretHint").asString())
                .isEqualTo(NEXT_SOURCE_SECRET.substring(NEXT_SOURCE_SECRET.length() - 4));
        JsonNode destination = admin(mvc.get().uri("/api/destinations/" + destinationA)).json();
        assertThat(destination.get("headerNames").valueStream().map(JsonNode::asString))
                .containsExactly("X-Api-Key");
        assertThat(destination.get("signingSecretSet").asBoolean()).isTrue();
        assertThat(destination.get("signingSecretHint").asString())
                .isEqualTo(NEXT_SIGNING_SECRET_A.substring(NEXT_SIGNING_SECRET_A.length() - 4));
        JsonNode event = admin(mvc.get().uri("/api/events/" + eventId)).json();
        assertThat(hidden(event.get("headers")))
                .containsExactlyInAnyOrder("Authorization", "Cookie", "X-Hub-Signature-256");
        int attempts = 0;
        for (JsonNode delivery : event.get("deliveries")) {
            for (JsonNode attempt : delivery.get("attempts")) {
                assertThat(hidden(attempt.get("responseHeaders"))).containsExactly("Set-Cookie");
                attempts++;
            }
        }
        assertThat(attempts)
                .as(
                        "two that failed, two retries, two of the replay, two of the agent's"
                                + " replay, two of the replay to a destination that"
                                + " acknowledges later")
                .isEqualTo(10);
        JsonNode own = admin(mvc.get().uri("/api/events/" + ownHeaderEventId)).json();
        assertThat(own.get("verified").asBoolean()).as("it was signed in that header").isTrue();
        assertThat(hidden(own.get("headers"))).containsExactly(OWN_SIGNATURE_HEADER);
    }

    @Test
    void logHasNoSecret(CapturedOutput output) {
        fill();
        empty();

        String log = output.getAll();
        assertThat(log)
                .as("the log has what the test did")
                .contains("The admin account was created in the setup of the web UI.")
                .contains(sourceId)
                .contains(destinationA);
        for (Secret secret : secrets) {
            assertThat(log).as(secret.what).doesNotContain(secret.value);
        }
        assertThat(log).doesNotContain(TestAdmin.EMAIL);
    }

    /**
     * What the database keeps as it is, is what Postfly has to have back as it was: what a webhook
     * came with, what a destination answered, and where a source and a destination are. A password,
     * a session and a key are kept as a hash, and every other secret is encrypted.
     */
    @Test
    void databaseKeepsNoSecretAsItIsButWhatAWebhookCameWith() {
        fill();

        StringBuilder rows = new StringBuilder();
        List<String> tables =
                jdbc.sql("SELECT tablename FROM pg_tables WHERE schemaname = 'public'")
                        .query(String.class)
                        .list();
        for (String table : tables) {
            // A column of bytes is written as hex here.
            jdbc.sql("SELECT row_to_json(r)::text FROM \"%s\" r".formatted(table))
                    .query(String.class)
                    .list()
                    .forEach(row -> rows.append(row).append('\n'));
        }
        String kept = rows.toString();

        assertThat(tables).contains("users", "sessions", "api_keys", "sources", "destinations");
        for (Secret secret : secrets) {
            boolean found = kept.contains(secret.value) || kept.contains(hex(secret.value));
            assertThat(found)
                    .as("%s is in the database as it is", secret.what)
                    .isEqualTo(secret.stored);
        }
    }

    /**
     * A destination is sent the webhook as it came, and what was entered for this destination. It
     * is sent nothing of another destination, of the source or of the admin.
     */
    @Test
    void destinationIsSentItsOwnSecretsAndNoOthers() {
        fill();

        List<String> problems = new ArrayList<>();
        Map<String, StringBuilder> sent = Map.of(A, new StringBuilder(), B, new StringBuilder());
        for (StubDestination.Request request : stub.requests()) {
            String to = request.target().startsWith(A) ? A : B;
            StringBuilder text = new StringBuilder(request.target()).append('\n');
            for (Header header : request.headers()) {
                text.append(header.name()).append(": ").append(header.value()).append('\n');
            }
            text.append(new String(request.body(), StandardCharsets.UTF_8));
            sent.get(to).append(text).append('\n');
            assertThat(request.header("Postfly-Signature")).as("it is signed").isNotNull();
        }
        for (Secret secret : secrets) {
            for (String to : List.of(A, B)) {
                boolean has = sent.get(to).toString().contains(secret.value);
                boolean may = secret.sentTo.contains(to);
                if (has != may) {
                    problems.add(
                            "%s %s sent to destination %s"
                                    .formatted(secret.what, has ? "was" : "was not", to));
                }
            }
        }

        assertThat(problems).isEmpty();
        assertThat(stub.requests())
                .as(
                        "a test request, six deliveries, the two of the agent's replay and the"
                                + " two of the replay to a destination that acknowledges later")
                .hasSize(11);
    }

    // Requests

    private Exchange nobody(MockMvcTester.MockMvcRequestBuilder request) {
        return ask(TestAdmin.withCsrfToken(request));
    }

    private Exchange admin(MockMvcTester.MockMvcRequestBuilder request) {
        return ask(TestAdmin.signedIn(request, session));
    }

    private Exchange withKey(MockMvcTester.MockMvcRequestBuilder request, String key) {
        return ask(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + key));
    }

    private static MockMvcTester.MockMvcRequestBuilder json(
            MockMvcTester.MockMvcRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockMvcTester.MockMvcRequestBuilder webhook(byte[] body, String signature) {
        return mvc.post()
                .uri("/in/" + slug)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .header("X-GitHub-Event", "ping")
                .header("X-GitHub-Delivery", "sweep-delivery-1")
                .header("X-Hub-Signature-256", signature)
                .header("Authorization", "Bearer " + SENDER_TOKEN)
                .header("Cookie", "sid=" + SENDER_COOKIE);
    }

    private Exchange ask(MockMvcTester.MockMvcRequestBuilder request) {
        MvcTestResult result = request.exchange();
        MockHttpServletRequest sent = result.getRequest();
        MockHttpServletResponse response = result.getResponse();
        StringBuilder headers = new StringBuilder();
        for (String name : response.getHeaderNames()) {
            for (String value : response.getHeaders(name)) {
                headers.append(name).append(": ").append(value).append('\n');
            }
        }
        Exchange exchange =
                new Exchange(
                        exchanges.size(),
                        sent.getMethod(),
                        sent.getRequestURI(),
                        response.getStatus(),
                        headers.toString(),
                        ApiAnswers.textOf(result),
                        audit.added());
        exchanges.add(exchange);
        return exchange;
    }

    /**
     * Calls a tool of the MCP server as an agent does, and keeps what the audit log is to note of
     * the call: the changes that the tool makes through a service, each as its action, then the
     * call itself.
     */
    private Exchange tool(String key, String name, String arguments, String... changes) {
        Exchange exchange =
                withKey(
                        json(
                                mvc.post()
                                        .uri(MCP)
                                        .header(
                                                HttpHeaders.ACCEPT,
                                                "application/json, text/event-stream"),
                                """
                                {"jsonrpc": "2.0", "id": %d, "method": "tools/call",
                                 "params": {"name": "%s", "arguments": %s}}
                                """
                                        .formatted(exchanges.size(), name, arguments)),
                        key);
        String keyId = key.equals(agent) ? agentId : this.keyId;
        List<String> noted = new ArrayList<>();
        for (String change : changes) {
            noted.add(change);
        }
        noted.add("mcp.tool_call " + (key.equals(agent) ? "ok" : "denied"));
        toolCalls.put(exchange.number(), new ToolCall(name, keyId, noted));
        return exchange;
    }

    /** The result of a tool, as it answered it. */
    private static JsonNode structured(Exchange exchange) {
        return exchange.json().at("/result/structuredContent");
    }

    private static String emailAnd(String password) {
        return "{\"email\": \"%s\", \"password\": \"%s\"}".formatted(TestAdmin.EMAIL, password);
    }

    private static String github(String secret) {
        return "{\"name\": \"Shop\", \"verifier\": \"github\", \"secret\": \"%s\"}"
                .formatted(secret);
    }

    private static String ownHeader(String secret) {
        return """
        {"name": "Orders", "verifier": "hmac", "secret": "%s",
         "verifierConfig": {"header": "%s"}}
        """
                .formatted(secret, OWN_SIGNATURE_HEADER);
    }

    private String destination(String name, String path, String token, String signingSecret) {
        return """
        {"name": "%s", "url": "%s", "headers": {"X-Api-Key": "%s"}, "signingSecret": "%s"}
        """
                .formatted(name, stub.url(path), token, signingSecret);
    }

    private String to(String destinationId) {
        return """
        {"sourceId": "%s", "destinationId": "%s", "retryPolicy": {"maxAttempts": 1}}
        """
                .formatted(sourceId, destinationId);
    }

    /** What a destination answers: with a cookie of its own, and with a text. */
    private static StubDestination.Answer answered(int status) {
        return StubDestination.answer(
                status,
                "{\"said\": \"%s\"}".formatted(ANSWER_TEXT),
                new Header("Content-Type", "application/json"),
                new Header("Set-Cookie", "sid=" + ANSWER_COOKIE));
    }

    /** Sends what is due, as a worker does. The worker of the tests' application is off. */
    private void deliverWhatIsDue() {
        List<Delivery> claimed = deliveries.claimDue(100, Duration.ofSeconds(30), Map.of());
        assertThat(claimed).as("the deliveries that are due").hasSize(2);
        claimed.forEach(runner::run);
    }

    // What an answer says

    private static String idOf(Exchange exchange) {
        return exchange.json().get("id").asString();
    }

    private static String sessionTokenOf(Exchange exchange) {
        for (String line : exchange.headers().split("\n")) {
            if (line.startsWith("Set-Cookie: postfly_session=")) {
                String cookie = line.substring("Set-Cookie: postfly_session=".length());
                return cookie.substring(0, cookie.indexOf(';'));
            }
        }
        throw new AssertionError("No session was started by " + exchange.line());
    }

    private static String deliveryTo(String destinationId, Exchange event) {
        for (JsonNode delivery : event.json().get("deliveries")) {
            if (delivery.get("destinationId").asString().equals(destinationId)) {
                assertThat(delivery.get("state").asString()).isEqualTo("FAILED");
                return delivery.get("id").asString();
            }
        }
        throw new AssertionError("No delivery to destination " + destinationId);
    }

    /** The names of the headers that are shown without their values. */
    private static List<String> hidden(JsonNode headers) {
        List<String> names = new ArrayList<>();
        for (JsonNode header : headers) {
            if (header.get("redacted").asBoolean()) {
                assertThat(header.get("value").isNull()).isTrue();
                names.add(header.get("name").asString());
            }
        }
        return names;
    }

    private Optional<Operation> operationOf(Exchange exchange) {
        List<Operation> found = new ArrayList<>();
        for (Operation operation : ServedDocument.operationsOf(document)) {
            String paths = operation.path().replaceAll("\\{[^}]+}", "[^/]+");
            if (operation.method().equals(exchange.method()) && exchange.path().matches(paths)) {
                found.add(operation);
            }
        }
        assertThat(found).as("the operations of %s", exchange.line()).hasSizeLessThan(2);
        return found.stream().findFirst();
    }

    private String passwordHash() {
        return jdbc.sql("SELECT password_hash FROM users").query(String.class).single();
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private static String hex(String text) {
        return hex(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
