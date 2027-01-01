package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.postfly.ApiGuide;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.audit.AuditAction;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The MCP server over HTTP, with the clients of the MCP SDK of both eras of the protocol: who gets
 * in, which address a browser page may be at, and a call of a tool with what it notes.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class McpServerTests {

    /** The request of a client of the latest revision that lists the tools. */
    private static final String LIST_TOOLS =
            """
            {"jsonrpc": "2.0", "id": 1, "method": "tools/list", "params": {"_meta": {
              "io.modelcontextprotocol/protocolVersion": "2026-07-28",
              "io.modelcontextprotocol/clientCapabilities": {}}}}\
            """;

    @LocalServerPort private int port;

    @Value("${POSTFLY_METRICS_TOKEN}")
    private String metricsToken;

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    private Cookie session;
    private String key;

    @BeforeEach
    void setUp() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        key = TestAdmin.createKey(mvc, session, "read");
        jdbc.sql("DELETE FROM audit_log").update();
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void requestWithoutAKeyIsUnauthorized() throws Exception {
        HttpResponse<String> answer = post(Map.of());

        assertThat(answer.statusCode()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(answer.headers().firstValue("WWW-Authenticate")).contains("Bearer");
        assertThat(errorCodeOf(answer)).isEqualTo("unauthenticated");
    }

    @Test
    void sessionOfTheAdminAloneIsUnauthorized() throws Exception {
        HttpResponse<String> answer =
                post(Map.of("Cookie", "postfly_session=" + session.getValue()));

        assertThat(answer.statusCode()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    void keyThatIsNoneIsUnauthorized() throws Exception {
        HttpResponse<String> answer = post(Map.of("Authorization", "Bearer pf_notakey"));

        assertThat(answer.statusCode()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(answer.headers().firstValue("WWW-Authenticate"))
                .contains("Bearer error=\"invalid_token\"");
    }

    @Test
    void revokedKeyIsUnauthorized() throws Exception {
        assertThat(post(Map.of("Authorization", "Bearer " + key)).statusCode()).isEqualTo(200);
        String id = jdbc.sql("SELECT id FROM api_keys").query(String.class).single();
        assertThat(TestAdmin.signedIn(mvc.delete().uri("/api/api-keys/" + id), session))
                .hasStatus(HttpStatus.NO_CONTENT);

        HttpResponse<String> answer = post(Map.of("Authorization", "Bearer " + key));

        assertThat(answer.statusCode()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    void pageAtTheAddressOfPostflyGetsIn() throws Exception {
        HttpResponse<String> answer =
                post(Map.of("Authorization", "Bearer " + key, "Origin", "http://localhost:8080"));

        assertThat(answer.statusCode()).isEqualTo(200);
    }

    @Test
    void pageAtAnotherAddressIsForbiddenWhateverItsKey() throws Exception {
        for (String origin :
                List.of(
                        "https://evil.test",
                        "http://localhost:8081",
                        "https://localhost:8080",
                        "null")) {
            HttpResponse<String> answer =
                    post(Map.of("Authorization", "Bearer " + key, "Origin", origin));

            assertThat(answer.statusCode()).as(origin).isEqualTo(HttpStatus.FORBIDDEN.value());
            assertThat(errorCodeOf(answer)).isEqualTo("origin_not_allowed");
        }
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Long.class).single()).isZero();
    }

    @Test
    void clientOfTheHandshakeCallsATool() {
        Source source = data.source("billing");

        try (var client = McpClients.handshake(port, key)) {
            assertThat(client.getServerInfo().name()).isEqualTo("postfly");
            assertThat(client.listTools().tools())
                    .extracting(McpSchema.Tool::name)
                    .contains(OverviewTool.NAME);

            McpSchema.CallToolResult result = client.callTool(callOf(OverviewTool.NAME, Map.of()));

            assertThat(result.isError()).isFalse();
            assertThat(textOf(result.content().get(0))).startsWith("1 source, 0 destinations");
            JsonNode structured = JsonMapper.shared().valueToTree(result.structuredContent());
            assertThat(structured.at("/sources/0/id").asString())
                    .isEqualTo(source.getId().toString());
            assertThat(structured.at("/sources/0/ingestUrl").asString())
                    .isEqualTo("http://localhost:8080/in/billing");
            assertThat(JsonMapper.shared().readTree(textOf(result.content().get(1))))
                    .isEqualTo(structured);
        }
    }

    @Test
    void clientOfTheLatestRevisionCallsATool() {
        data.source("billing");

        var client = McpClients.latest(port, key);
        assertThat(client.discover().supportedVersions()).containsExactly("2026-07-28");
        assertThat(client.tools().list().tools())
                .extracting(io.modelcontextprotocol.modern.McpSchema.Tool::name)
                .contains(OverviewTool.NAME);

        io.modelcontextprotocol.modern.McpSchema.CallToolResult result =
                client.tool(OverviewTool.NAME).call();

        assertThat(result.isError()).isFalse();
        JsonNode structured = JsonMapper.shared().valueToTree(result.structuredContent());
        assertThat(structured.at("/sources/0/slug").asString()).isEqualTo("billing");
    }

    /**
     * No tool asks a client for more before it answers, so the server of the latest revision hands
     * out no state of a request, and refuses one that a client sends before any tool runs.
     */
    @Test
    void stateOfARequestThatAClientSendsIsRefused() throws Exception {
        HttpResponse<String> answer =
                post(
                        """
                        {"jsonrpc": "2.0", "id": 2, "method": "tools/call", "params": {
                          "name": "get_overview", "arguments": {}, "requestState": "made-up",
                          "_meta": {"io.modelcontextprotocol/protocolVersion": "2026-07-28",
                            "io.modelcontextprotocol/clientCapabilities": {}}}}\
                        """,
                        Map.of(
                                "Authorization",
                                "Bearer " + key,
                                "Mcp-Method",
                                "tools/call",
                                "Mcp-Name",
                                OverviewTool.NAME));

        JsonNode error = JsonMapper.shared().readTree(answer.body()).get("error");
        assertThat(error.get("code").asInt()).as(answer.body()).isEqualTo(-32602);
        assertThat(error.get("message").asString()).isEqualTo("Invalid or expired requestState");
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Long.class).single()).isZero();
    }

    @Test
    void toolsThatOnlyReadSayso() {
        try (var client = McpClients.handshake(port, key)) {
            McpSchema.Tool overview =
                    client.listTools().tools().stream()
                            .filter(tool -> tool.name().equals(OverviewTool.NAME))
                            .findFirst()
                            .orElseThrow();

            assertThat(overview.annotations().readOnlyHint()).isTrue();
            assertThat(overview.annotations().openWorldHint()).isFalse();
            assertThat(overview.inputSchema().get("additionalProperties")).isEqualTo(false);
        }
    }

    @Test
    void callOfAToolIsNotedAsDoneByAnAgent() {
        try (var client = McpClients.handshake(port, key)) {
            client.callTool(callOf(OverviewTool.NAME, Map.of()));
        }

        Map<String, Object> entry = jdbc.sql("SELECT * FROM audit_log").query().singleRow();
        String keyId = jdbc.sql("SELECT id::text FROM api_keys").query(String.class).single();
        assertThat(entry.get("actor_type")).isEqualTo("mcp");
        assertThat(entry.get("actor_id").toString()).isEqualTo(keyId);
        assertThat((String) entry.get("actor_label")).isEqualTo(key.substring(0, 11));
        assertThat(entry.get("action")).isEqualTo("mcp.tool_call");
        assertThat(entry.get("result")).isEqualTo("ok");
        JsonNode details = JsonMapper.shared().readTree(entry.get("details").toString());
        assertThat(details.get("tool").asString()).isEqualTo(OverviewTool.NAME);
        assertThat(details.get("arguments").isEmpty()).isTrue();
        assertThat(details.get("durationMs").isIntegralNumber()).isTrue();
    }

    /** What the details of a call have is what the guide to the API says that they have. */
    @Test
    void detailsOfACallAreThoseThatTheGuideNames() {
        assumeTrue(ApiGuide.read().isPresent(), "docs/api.md is not next to the backend folder");
        try (var client = McpClients.handshake(port, key)) {
            client.callTool(callOf(OverviewTool.NAME, Map.of()));
            client.callTool(
                    callOf(GetEventTool.NAME, Map.of("eventId", UUID.randomUUID().toString())));
        }

        Set<String> names = new TreeSet<>();
        for (String text :
                jdbc.sql("SELECT details::text FROM audit_log").query(String.class).list()) {
            names.addAll(JsonMapper.shared().readTree(text).propertyNames());
        }
        assertThat(names).contains("tool", "arguments", "durationMs", "toolError");
        assertThat(
                        ApiGuide.literals(
                                ApiGuide.read()
                                        .orElseThrow()
                                        .meanings("### Actions")
                                        .get(AuditAction.MCP_TOOL_CALL.value())))
                .containsAll(names);
    }

    /**
     * A call whose arguments do not fit the schema of its tool is refused before the tool, as the
     * API refuses a request that it cannot use: it is neither noted nor counted, and the log does
     * not repeat it.
     */
    @Test
    void argumentsThatDoNotFitTheToolAreRefusedBeforeIt(CapturedOutput output)
            throws UnsupportedEncodingException {
        double before = calls(OverviewTool.NAME, "invalid") + calls(OverviewTool.NAME, "ok");
        Map<String, Object> arguments = Map.of("a secret as a name", 1);
        try (var client = McpClients.handshake(port, key)) {
            assertThat(client.callTool(callOf(OverviewTool.NAME, arguments)).isError()).isTrue();
        }
        assertThat(
                        McpClients.latest(port, key)
                                .tool(OverviewTool.NAME)
                                .arguments(arguments)
                                .call()
                                .isError())
                .isTrue();

        assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Long.class).single()).isZero();
        assertThat(calls(OverviewTool.NAME, "invalid") + calls(OverviewTool.NAME, "ok"))
                .isEqualTo(before);
        assertThat(output.getAll()).doesNotContain("a secret as a name");
    }

    @Test
    void keyThatCalledTooManyToolsIsToldToWaitAndThatIsNotNoted() {
        int done = 0;
        try (var client = McpClients.handshake(port, key)) {
            // The calls come back at two a second while these are made, so a few more get through.
            McpSchema.CallToolResult refused = null;
            while (refused == null && done < 2 * ToolCallLimit.CALLS_A_MINUTE) {
                McpSchema.CallToolResult result =
                        client.callTool(callOf(OverviewTool.NAME, Map.of()));
                if (result.isError()) {
                    refused = result;
                } else {
                    done++;
                }
            }

            assertThat(done).isGreaterThanOrEqualTo(ToolCallLimit.CALLS_A_MINUTE);
            assertThat(refused).isNotNull();
            JsonNode error = JsonMapper.shared().valueToTree(refused.structuredContent());
            assertThat(error.at("/error/code").asString()).isEqualTo("rate_limited");
            assertThat(error.at("/error/details/retryAfterSeconds").asInt()).isPositive();
            assertThat(textOf(refused.content().get(0)))
                    .startsWith("This API key called more than 120 tools in the last minute.");
        }
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Long.class).single())
                .isEqualTo(done);
    }

    @Test
    void callsAreCountedByToolAndResult() throws Exception {
        double before = calls(OverviewTool.NAME, "ok");

        try (var client = McpClients.handshake(port, key)) {
            client.callTool(callOf(OverviewTool.NAME, Map.of()));
            client.callTool(callOf(OverviewTool.NAME, Map.of("nothing", true)));
        }

        assertThat(calls(OverviewTool.NAME, "ok")).isEqualTo(before + 1);
        assertThat(calls(OverviewTool.NAME, "denied")).isNotNegative();
    }

    @Test
    void getAndDeleteAreNotAllowed() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        for (String method : List.of("GET", "DELETE")) {
            HttpResponse<String> answer =
                    http.send(
                            HttpRequest.newBuilder(uri())
                                    .method(method, HttpRequest.BodyPublishers.noBody())
                                    .header("Authorization", "Bearer " + key)
                                    .build(),
                            HttpResponse.BodyHandlers.ofString());

            assertThat(answer.statusCode()).as(method).isEqualTo(405);
        }
    }

    private HttpResponse<String> post(Map<String, String> headers)
            throws IOException, InterruptedException {
        Map<String, String> listing = new LinkedHashMap<>(headers);
        listing.putIfAbsent("Mcp-Method", "tools/list");
        return post(LIST_TOOLS, listing);
    }

    /** Sends the request of a client of the latest revision, with these headers too. */
    private HttpResponse<String> post(String body, Map<String, String> headers)
            throws IOException, InterruptedException {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(uri())
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .header("MCP-Protocol-Version", "2026-07-28");
        headers.forEach(request::header);
        return HttpClient.newHttpClient()
                .send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** How many calls of a tool the metric has with this result. */
    private double calls(String tool, String result) throws UnsupportedEncodingException {
        String scrape =
                mvc.get()
                        .uri("/actuator/prometheus")
                        .header("Authorization", "Bearer " + metricsToken)
                        .exchange()
                        .getResponse()
                        .getContentAsString();
        String sample =
                "postfly_mcp_tool_calls_total{result=\"%s\",tool=\"%s\"} ".formatted(result, tool);
        return scrape.lines()
                .filter(line -> line.startsWith(sample))
                .map(line -> Double.parseDouble(line.substring(sample.length())))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No sample " + sample));
    }

    private static McpSchema.CallToolRequest callOf(String tool, Map<String, Object> arguments) {
        return McpSchema.CallToolRequest.builder(tool).arguments(arguments).build();
    }

    private URI uri() {
        return URI.create("http://127.0.0.1:" + port + McpServers.ENDPOINT);
    }

    private static String errorCodeOf(HttpResponse<String> answer) {
        return JsonMapper.shared().readTree(answer.body()).at("/error/code").asString();
    }

    private static String textOf(McpSchema.Content content) {
        return ((McpSchema.TextContent) content).text();
    }
}
