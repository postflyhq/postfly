package org.postfly.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.bodyOf;

import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.audit.AuditEntries;
import org.postfly.audit.AuditedRequests;
import org.postfly.openapi.ServedDocument;
import org.postfly.openapi.ServedDocument.Operation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the OpenAPI document says about who gets in, held against what the API does: every operation
 * of the document is asked in every way that there is, with and without a session, a CSRF token and
 * an API key, and has to answer as the document says.
 */
@IntegrationTest
class ApiAccessDocumentTests {

    private static final String SESSION = "session";
    private static final String CSRF_TOKEN = "csrfToken";
    private static final String API_KEY = "apiKey";

    private static final String READ = "read";
    private static final String WRITE = "write";

    private static final Set<String> SESSION_AND_TOKEN = Set.of(SESSION, CSRF_TOKEN);

    private static final String SOME_ID = "0193a6b2-7c1e-7000-8000-000000000001";

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private JdbcClient jdbc;

    @Autowired private AdminAccounts accounts;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlers;

    private AuditEntries audit;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        data.deleteEverything();
        audit = new AuditEntries(jdbc);
    }

    @Test
    void documentNamesTheThreeThingsThatARequestCanShow() {
        JsonNode schemes = document().get("components").get("securitySchemes");

        assertThat(schemes.propertyNames()).containsExactly(SESSION, CSRF_TOKEN, API_KEY);
        assertThat(withoutDescription(schemes.get(SESSION)))
                .isEqualTo("{\"type\":\"apiKey\",\"name\":\"postfly_session\",\"in\":\"cookie\"}");
        assertThat(withoutDescription(schemes.get(CSRF_TOKEN)))
                .isEqualTo("{\"type\":\"apiKey\",\"name\":\"X-XSRF-TOKEN\",\"in\":\"header\"}");
        assertThat(withoutDescription(schemes.get(API_KEY)))
                .isEqualTo("{\"type\":\"http\",\"scheme\":\"bearer\"}");
        for (JsonNode scheme : schemes) {
            assertThat(scheme.get("description").stringValue()).endsWith(".");
        }
    }

    @Test
    void everyOperationSaysWhoGetsInAndNothingSaysItForAll() {
        JsonNode document = document();

        assertThat(document.has("security")).isFalse();
        for (Operation operation : ServedDocument.operationsOf(document)) {
            assertThat(operation.says().has("security"))
                    .as("the ways in of %s", operation.line())
                    .isTrue();
        }
    }

    @Test
    void everyOperationLetsInWhoTheDocumentSaysAndNobodyElse() {
        List<Operation> operations = ServedDocument.operationsOf(document());
        int asked = 0;
        for (Operation operation : operations) {
            for (Set<String> shown : everyWayOfAsking()) {
                // A new instance for each request: one of them signs out.
                data.deleteEverything();
                Cookie session = TestAdmin.setUp(mvc);
                String key = TestAdmin.createKey(mvc, session);
                audit.added();

                MvcTestResult result = ask(operation, shown, session, key);

                assertThat(outcomeOf(result))
                        .as("%s, asked with %s", operation.line(), shown)
                        .isEqualTo(expected(operation, shown));
                checkWhatIsNoted(operation, shown, result);
                asked++;
            }
        }
        assertThat(asked).isEqualTo(operations.size() * 8).isGreaterThan(250);
    }

    /**
     * A key with one scope, asked for every operation: it gets in where the document names its
     * scope or none, and is told which scope it lacks everywhere else that a key may ask.
     */
    @Test
    void everyOperationTakesAKeyWithTheScopeThatTheDocumentNames() {
        List<Operation> operations = ServedDocument.operationsOf(document());
        Map<String, Set<String>> refused = new TreeMap<>();
        int asked = 0;
        for (Operation operation : operations) {
            for (String scope : List.of(READ, WRITE)) {
                data.deleteEverything();
                Cookie session = TestAdmin.setUp(mvc);
                String key = TestAdmin.createKey(mvc, session, scope);
                audit.added();

                MvcTestResult result = ask(operation, Set.of(API_KEY), session, key);
                String outcome = outcomeOf(result);

                assertThat(outcome)
                        .as("%s, asked with a key that may %s", operation.line(), scope)
                        .isEqualTo(expectedOfAKeyThatMay(operation, scope));
                if (outcome.equals("403 insufficient_scope")) {
                    refused.computeIfAbsent(scope, any -> new TreeSet<>()).add(operation.line());
                }
                checkWhatIsNoted(operation, Set.of(API_KEY), result);
                asked++;
            }
        }
        assertThat(asked).isEqualTo(operations.size() * 2);
        assertThat(refused.get(READ))
                .as("a key that may read changes nothing")
                .hasSizeGreaterThan(15);
        assertThat(refused.get(WRITE))
                .as("a key that may write reads nothing")
                .hasSizeGreaterThan(10);
    }

    /**
     * A key that may read can ask every read, and a key that may write every change, apart from
     * where anyone may ask and what takes a user. A request with {@code POST} that changes nothing
     * is a read.
     */
    @Test
    void keyNeedsTheScopeReadToReadAndTheScopeWriteToChange() {
        for (Operation operation : ServedDocument.operationsOf(document())) {
            Map<String, List<String>> ways = scopesOf(operation);
            if (!ways.containsKey(API_KEY)) {
                continue;
            }
            List<String> expected;
            if (List.of(SecurityConfig.PUBLIC_API).contains(operation.path())) {
                expected = List.of();
            } else if (onlyReads(operation)) {
                expected = List.of(READ);
            } else {
                expected = List.of(WRITE);
            }
            assertThat(ways.get(API_KEY)).as(operation.line()).isEqualTo(expected);
        }
    }

    /**
     * What let a request in once and counts no longer. Every operation is asked with each of these,
     * and has to answer as it answers a request that shows nothing of the kind: a session that
     * ended is no session. A key is turned away everywhere, also where anyone may ask, because a
     * request with a key is answered by its key alone.
     */
    @Test
    void everyOperationTurnsAwayAKeyAndASessionThatCountNoLonger() {
        List<Operation> operations = ServedDocument.operationsOf(document());
        Map<String, BiFunction<Cookie, String, Sent>> ways = whatCountsNoLonger();
        int asked = 0;
        for (Operation operation : operations) {
            for (Map.Entry<String, BiFunction<Cookie, String, Sent>> way : ways.entrySet()) {
                data.deleteEverything();
                Cookie session = TestAdmin.setUp(mvc);
                String key = TestAdmin.createKey(mvc, session);

                Sent sent = way.getValue().apply(session, key);
                Set<String> shown = sent.key() != null ? Set.of(API_KEY) : SESSION_AND_TOKEN;
                MvcTestResult result = ask(operation, shown, sent.session(), sent.key());

                assertThat(outcomeOf(result))
                        .as("%s, asked with %s", operation.line(), way.getKey())
                        .isEqualTo(
                                sent.key() != null
                                        ? "401 invalid_api_key"
                                        : expected(operation, Set.of(CSRF_TOKEN)));
                asked++;
            }
        }
        assertThat(ways).hasSize(9);
        assertThat(asked).isEqualTo(operations.size() * 9).isGreaterThan(290);
    }

    /** That each of these does let a request in until it is made worthless. */
    @Test
    void whatCountsNoLongerDidCountBefore() {
        for (Map.Entry<String, BiFunction<Cookie, String, Sent>> way :
                whatCountsNoLonger().entrySet()) {
            if (way.getKey().contains("never was")) {
                continue;
            }
            data.deleteEverything();
            Cookie session = TestAdmin.setUp(mvc);
            String key = TestAdmin.createKey(mvc, session);
            assertThat(mvc.get().uri("/api/sources").cookie(session)).hasStatusOk();
            assertThat(withKey(mvc.get().uri("/api/sources"), key)).hasStatusOk();

            Sent sent = way.getValue().apply(session, key);

            MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri("/api/sources");
            assertThat(
                            sent.key() != null
                                    ? withKey(request, sent.key())
                                    : request.cookie(sent.session()))
                    .as(way.getKey())
                    .hasStatus(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void operationsThatAnyoneCanAskAreTheOnesThatLeadToASignIn() {
        Set<String> open = new TreeSet<>();
        Set<String> forUsersOnly = new TreeSet<>();
        for (Operation operation : ServedDocument.operationsOf(document())) {
            List<Set<String>> ways = waysIn(operation);
            if (ways.isEmpty() || ways.stream().noneMatch(way -> way.contains(SESSION))) {
                open.add(operation.line());
            } else if (ways.stream().noneMatch(way -> way.contains(API_KEY))) {
                forUsersOnly.add(operation.line());
            }
        }

        assertThat(open)
                .containsExactly(
                        "GET /api/auth/session",
                        "POST /api/auth/login",
                        "POST /api/auth/logout",
                        "POST /api/auth/setup");
        assertThat(forUsersOnly)
                .as("a key cannot manage keys")
                .containsExactly(
                        "DELETE /api/api-keys/{id}", "GET /api/api-keys", "POST /api/api-keys");
    }

    /** What a request sends to get in: the cookie of a session, or a key. */
    private record Sent(Cookie session, String key) {}

    /**
     * The ways in which a key or a session stops to count, by their names. Each one is given the
     * session of the admin and a key, makes one of them worthless and returns it.
     */
    private Map<String, BiFunction<Cookie, String, Sent>> whatCountsNoLonger() {
        Map<String, BiFunction<Cookie, String, Sent>> ways = new LinkedHashMap<>();
        ways.put(
                "a key that was revoked",
                (session, key) -> {
                    MvcTestResult keys = mvc.get().uri("/api/api-keys").cookie(session).exchange();
                    String id = bodyOf(keys).get("items").get(0).get("id").asString();
                    assertThat(TestAdmin.signedIn(mvc.delete().uri("/api/api-keys/" + id), session))
                            .hasStatus(HttpStatus.NO_CONTENT);
                    return new Sent(null, key);
                });
        ways.put(
                "a key that never was",
                (session, key) -> new Sent(null, "pf_" + "n0SuchKeyOfAny".repeat(4).substring(13)));
        ways.put(
                "a key with another last character",
                (session, key) -> {
                    String last = key.endsWith("A") ? "B" : "A";
                    return new Sent(null, key.substring(0, key.length() - 1) + last);
                });
        ways.put("a key in small letters", (session, key) -> new Sent(null, key.toLowerCase()));
        ways.put(
                "a session that was signed out",
                (session, key) -> {
                    assertThat(TestAdmin.signedIn(mvc.post().uri("/api/auth/logout"), session))
                            .hasStatus(HttpStatus.NO_CONTENT);
                    return new Sent(session, null);
                });
        ways.put(
                "a session that ran out",
                (session, key) -> {
                    age("expires_at", Duration.ofSeconds(1));
                    return new Sent(session, null);
                });
        ways.put(
                "a session that went unused for too long",
                (session, key) -> {
                    age("last_seen_at", Sessions.MAY_GO_UNUSED.plusSeconds(1));
                    return new Sent(session, null);
                });
        ways.put(
                "a session from before the password was reset",
                (session, key) -> {
                    accounts.resetPassword(TestAdmin.EMAIL, "another password of the tests");
                    return new Sent(session, null);
                });
        ways.put(
                "a session token that never was",
                (session, key) -> new Sent(new Cookie("postfly_session", "n".repeat(43)), null));
        return ways;
    }

    /**
     * Sets a time of every session to one in the past, by the clock of this machine, which is the
     * one that Postfly reads for its sessions.
     */
    private void age(String column, Duration ago) {
        int changed =
                jdbc.sql("UPDATE sessions SET %s = ?".formatted(column))
                        .param(Timestamp.from(Instant.now().minus(ago)))
                        .update();
        assertThat(changed).isEqualTo(1);
    }

    private static MockMvcTester.MockMvcRequestBuilder withKey(
            MockMvcTester.MockMvcRequestBuilder request, String key) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
    }

    private JsonNode document() {
        Cookie session = TestAdmin.setUp(mvc);
        JsonNode document = ServedDocument.read(mvc, session);
        data.deleteEverything();
        return document;
    }

    private static String withoutDescription(JsonNode scheme) {
        ObjectNode copy = (ObjectNode) scheme.deepCopy();
        copy.remove("description");
        return copy.toString();
    }

    /** Every set of the three things that a request can show, from none of them to all. */
    private static List<Set<String>> everyWayOfAsking() {
        List<Set<String>> ways = new ArrayList<>();
        for (int bits = 0; bits < 8; bits++) {
            Set<String> shown = new TreeSet<>();
            if ((bits & 1) != 0) {
                shown.add(SESSION);
            }
            if ((bits & 2) != 0) {
                shown.add(CSRF_TOKEN);
            }
            if ((bits & 4) != 0) {
                shown.add(API_KEY);
            }
            ways.add(shown);
        }
        return ways;
    }

    private MvcTestResult ask(Operation operation, Set<String> shown, Cookie session, String key) {
        HttpMethod method = HttpMethod.valueOf(operation.method());
        MockMvcTester.MockMvcRequestBuilder request =
                mvc.method(method).uri(operation.path().replace("{id}", SOME_ID));
        if (!method.equals(HttpMethod.GET) && !method.equals(HttpMethod.DELETE)) {
            request = request.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        if (shown.contains(SESSION)) {
            request = request.cookie(session);
        }
        if (shown.contains(CSRF_TOKEN)) {
            request = TestAdmin.withCsrfToken(request);
        }
        if (shown.contains(API_KEY)) {
            request = request.header(HttpHeaders.AUTHORIZATION, "Bearer " + key);
        }
        return request.exchange();
    }

    /**
     * What the audit log got from the request, which is what Postfly knows of it: a refusal of a
     * caller that it let in, and a change that was done. A request whose caller is not known is not
     * noted, and neither is a sign-out with nobody to sign out.
     */
    private void checkWhatIsNoted(Operation operation, Set<String> shown, MvcTestResult result) {
        int status = result.getResponse().getStatus();
        String outcome = outcomeOf(result);
        boolean byKey = shown.contains(API_KEY);
        String expected;
        if (status == 403 && !outcome.equals("403 csrf_token_invalid")) {
            expected = "denied";
        } else if (status / 100 == 2
                && !onlyReads(operation)
                && (!operation.id().equals("logout") || shown.contains(SESSION) && !byKey)) {
            expected = "ok";
        } else {
            expected = null;
        }
        List<AuditEntries.Noted> noted = audit.added();
        String what = "what %s, asked with %s, noted".formatted(operation.line(), shown);
        if (expected == null) {
            assertThat(noted).as(what).isEmpty();
            return;
        }
        assertThat(noted).as(what).hasSize(1);
        AuditEntries.Noted entry = noted.getFirst();
        assertThat(entry.result()).as(what).isEqualTo(expected);
        assertThat(entry.action())
                .as(what)
                .isEqualTo(AuditEntries.actionOf(handlers, operation.id()));
        assertThat(entry.actorType()).as(what).isEqualTo(byKey ? "api_key" : "user");
        assertThat(entry.actorId())
                .as(what)
                .isEqualTo(
                        jdbc.sql(
                                        byKey
                                                ? "SELECT id::text FROM api_keys"
                                                : "SELECT id::text FROM users")
                                .query(String.class)
                                .single());
        if (expected.equals("denied")) {
            assertThat(entry.details().get(AuditedRequests.OPERATION).stringValue())
                    .as(what)
                    .isEqualTo(operation.id());
            JsonNode scope = entry.details().get("scope");
            assertThat(scope == null ? null : scope.stringValue())
                    .as(what)
                    .isEqualTo(
                            outcome.equals("403 insufficient_scope")
                                    ? ApiScopes.neededBy(operation.method(), operation.path())
                                            .value()
                                    : null);
        }
    }

    /** Whether the operation changes nothing, so that it takes a key that may read. */
    private static boolean onlyReads(Operation operation) {
        return operation.method().equals("GET")
                || operation.method().equals("POST")
                        && ApiScopes.READS_BY_POST.contains(operation.path());
    }

    /** Whether the request got in, and if not, the code of the answer that turned it away. */
    private static String outcomeOf(MvcTestResult result) {
        int status = result.getResponse().getStatus();
        if (status != 401 && status != 403) {
            return "in";
        }
        return status + " " + bodyOf(result).get("error").get("code").stringValue();
    }

    /**
     * What the document says about a request that shows these things.
     *
     * <p>A way in is a set of things that a request has to show all of. A request with a key is
     * answered by its key alone, so what else it shows counts for nothing.
     */
    private static String expected(Operation operation, Set<String> shown) {
        List<Set<String>> ways = waysIn(operation);
        if (ways.isEmpty()) {
            return "in";
        }
        if (shown.contains(API_KEY)) {
            return ways.contains(Set.of(API_KEY)) ? "in" : "403 forbidden";
        }
        boolean takesAToken =
                ways.stream()
                        .filter(way -> !way.contains(API_KEY))
                        .allMatch(way -> way.contains(CSRF_TOKEN));
        if (takesAToken && !shown.contains(CSRF_TOKEN)) {
            return "403 csrf_token_invalid";
        }
        return ways.stream().anyMatch(shown::containsAll) ? "in" : "401 unauthenticated";
    }

    /**
     * What the document says about a request with a key that has this scope alone. A request with a
     * key is answered by its key alone, so a session next to it would count for nothing.
     */
    private static String expectedOfAKeyThatMay(Operation operation, String scope) {
        if (waysIn(operation).isEmpty()) {
            return "in";
        }
        List<String> needed = scopesOf(operation).get(API_KEY);
        if (needed == null) {
            return "403 forbidden";
        }
        return needed.isEmpty() || needed.contains(scope) ? "in" : "403 insufficient_scope";
    }

    /** The scopes that each way in names, by the name of the way that names a key. */
    private static Map<String, List<String>> scopesOf(Operation operation) {
        Map<String, List<String>> scopes = new TreeMap<>();
        for (JsonNode way : operation.says().get("security")) {
            for (Map.Entry<String, JsonNode> part : way.properties()) {
                List<String> names = new ArrayList<>();
                part.getValue().forEach(name -> names.add(name.stringValue()));
                scopes.put(part.getKey(), names);
            }
        }
        return scopes;
    }

    private static List<Set<String>> waysIn(Operation operation) {
        List<Set<String>> ways = new ArrayList<>();
        for (JsonNode way : operation.says().get("security")) {
            ways.add(new TreeSet<>(way.propertyNames()));
        }
        return ways;
    }
}
