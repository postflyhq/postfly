package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.connections.Connection;
import org.postfly.connections.ConnectionService;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationService;
import org.postfly.events.Event;
import org.postfly.sources.Source;
import org.postfly.sources.SourceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tools that change things, called by a client of the MCP Java SDK as an agent calls them. They
 * change what the requests of the API change, and the audit log notes the change as done by the
 * agent, next to the call of the tool.
 */
@IntegrationTest
class WriteToolsTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    private static final Set<String> WRITE_TOOLS =
            Set.of(
                    RetryDeliveryTool.NAME,
                    BulkRetryTool.NAME,
                    ReplayEventTool.NAME,
                    PauseDestinationTool.Pause.NAME,
                    PauseDestinationTool.Resume.NAME,
                    CreateSourceTool.NAME,
                    CreateDestinationTool.NAME,
                    CreateConnectionTool.NAME,
                    UpdateFiltersTool.NAME);

    @LocalServerPort private int port;

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    @Autowired private ToolCalls calls;

    private Cookie session;
    private String key;
    private McpSyncClient client;

    @BeforeEach
    void setUp() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        key = TestAdmin.createKey(mvc, session, "read", "write");
        client = McpClients.handshake(port, key);
        jdbc.sql("DELETE FROM audit_log").update();
    }

    @AfterEach
    void cleanUp() {
        client.close();
        data.deleteEverything();
    }

    @Test
    void keyThatMayWriteSeesTheToolsThatWriteAndWhatTheyDo() {
        List<McpSchema.Tool> tools = client.listTools().tools();

        assertThat(tools).extracting(McpSchema.Tool::name).containsAll(WRITE_TOOLS);
        assertThat(tools)
                .filteredOn(tool -> WRITE_TOOLS.contains(tool.name()))
                .allSatisfy(tool -> {
                    assertThat(tool.annotations().readOnlyHint()).isFalse();
                    assertThat(tool.annotations().destructiveHint()).isNotNull();
                    assertThat(tool.annotations().idempotentHint()).isNotNull();
                    assertThat(tool.annotations().openWorldHint()).isNotNull();
                });
        assertThat(
                        tools.stream()
                                .filter(tool -> tool.name().equals(UpdateFiltersTool.NAME))
                                .findFirst()
                                .orElseThrow()
                                .annotations()
                                .destructiveHint())
                .isTrue();
    }

    @Test
    void keyThatMayOnlyReadNeitherSeesNorCallsTheToolsThatWrite() {
        String reader = TestAdmin.createKey(mvc, session, "read");
        Destination destination = data.destination();
        jdbc.sql("DELETE FROM audit_log").update();

        try (McpSyncClient readOnly = McpClients.handshake(port, reader)) {
            assertThat(readOnly.listTools().tools())
                    .extracting(McpSchema.Tool::name)
                    .doesNotContainAnyElementsOf(WRITE_TOOLS);

            McpSchema.CallToolResult refused =
                    readOnly.callTool(
                            request(
                                    PauseDestinationTool.Pause.NAME,
                                    Map.of("destinationId", destination.getId())));

            assertThat(refused.isError()).isTrue();
            JsonNode error = JSON.valueToTree(refused.structuredContent()).get("error");
            assertThat(error.get("code").asString()).isEqualTo("insufficient_scope");
            assertThat(error.at("/details/scope").asString()).isEqualTo("write");
        }
        assertThat(paused(destination)).isFalse();
        Map<String, Object> entry = jdbc.sql("SELECT * FROM audit_log").query().singleRow();
        assertThat(entry.get("actor_type")).isEqualTo("mcp");
        assertThat(entry.get("action")).isEqualTo("mcp.tool_call");
        assertThat(entry.get("result")).isEqualTo("denied");
        JsonNode details = JSON.readTree(entry.get("details").toString());
        assertThat(details.get("tool").asString()).isEqualTo(PauseDestinationTool.Pause.NAME);
        assertThat(details.get("arguments").get(0).asString()).isEqualTo("destinationId");
        assertThat(details.get("scope").asString()).isEqualTo("write");
    }

    @Test
    void retryIsTheRetryOfTheApiAndIsNotedAsDoneByTheAgent() {
        Source billing = data.source("billing");
        Connection connection = data.connection(billing, data.destination());
        Event event = data.event(billing);
        UUID failed = failed(event, connection);

        JsonNode retried = call(RetryDeliveryTool.NAME, Map.of("deliveryId", failed));

        UUID retry = UUID.fromString(retried.at("/retry/id").asString());
        Map<String, Object> row =
                jdbc.sql("SELECT * FROM deliveries WHERE id = ?").param(retry).query().singleRow();
        assertThat(row.get("state")).isEqualTo("PENDING");
        assertThat(row.get("origin")).isEqualTo("manual_retry");
        assertThat(row.get("replay_of")).isEqualTo(failed);
        assertThat(retried.at("/retry/replayOf").asString()).isEqualTo(failed.toString());

        List<Map<String, Object>> entries =
                jdbc.sql("SELECT * FROM audit_log ORDER BY at, id").query().listOfRows();
        assertThat(entries)
                .extracting(entry -> entry.get("action") + " " + entry.get("actor_type"))
                .containsExactly("delivery.retry mcp", "mcp.tool_call mcp");
        assertThat(entries.getFirst().get("target_id")).isEqualTo(failed);

        assertThat(error(RetryDeliveryTool.NAME, Map.of("deliveryId", failed)))
                .isEqualTo("delivery_already_repeated");
        assertThat(error(RetryDeliveryTool.NAME, Map.of("deliveryId", UUID.randomUUID())))
                .isEqualTo("not_found");
    }

    @Test
    void replayGoesThroughTheConnectionsAsThatOfTheApi() {
        Source billing = data.source("billing");
        Connection toLedger = data.connection(billing, data.destination("http://127.0.0.1:9/a"));
        Connection toCrm = data.connection(billing, data.destination("http://127.0.0.1:9/b"));
        Event event = data.event(billing);

        JsonNode everywhere = call(ReplayEventTool.NAME, Map.of("eventId", event.getId()));
        JsonNode once =
                call(
                        ReplayEventTool.NAME,
                        Map.of(
                                "eventId",
                                event.getId(),
                                "connectionIds",
                                List.of(toCrm.getId().toString())));

        assertThat(everywhere.get("deliveries"))
                .extracting(delivery -> delivery.get("connectionId").asString())
                .containsExactlyInAnyOrder(toLedger.getId().toString(), toCrm.getId().toString());
        assertThat(once.get("deliveries")).hasSize(1);
        assertThat(
                        jdbc.sql("SELECT count(*) FROM deliveries WHERE origin = 'replay'")
                                .query(Long.class)
                                .single())
                .isEqualTo(3);
        assertThat(actions()).contains("event.replay mcp");
        assertThat(error(ReplayEventTool.NAME, Map.of("eventId", UUID.randomUUID())))
                .isEqualTo("not_found");
    }

    @Test
    void destinationIsPausedAndResumed() {
        Destination destination = data.destination();

        call(PauseDestinationTool.Pause.NAME, Map.of("destinationId", destination.getId()));
        assertThat(paused(destination)).isTrue();
        JsonNode again =
                call(PauseDestinationTool.Pause.NAME, Map.of("destinationId", destination.getId()));
        assertThat(again.get("paused").asBoolean()).isTrue();
        call(PauseDestinationTool.Resume.NAME, Map.of("destinationId", destination.getId()));
        assertThat(paused(destination)).isFalse();

        assertThat(actions()).contains("destination.pause mcp", "destination.resume mcp");
        assertThat(
                        error(
                                PauseDestinationTool.Pause.NAME,
                                Map.of("destinationId", UUID.randomUUID())))
                .isEqualTo("not_found");
    }

    @Test
    void sourceIsCreatedWithoutASecretAndSaysWhereItsWebhooksGo() {
        McpSchema.CallToolResult result =
                client.callTool(
                        request(
                                CreateSourceTool.NAME,
                                Map.of(
                                        "name",
                                        "GitHub",
                                        "slug",
                                        "github-hooks",
                                        "verifier",
                                        "github")));

        assertThat(result.isError()).isFalse();
        JsonNode source = JSON.valueToTree(result.structuredContent());
        assertThat(source.get("ingestUrl").asString())
                .isEqualTo("http://localhost:8080/in/github-hooks");
        assertThat(((McpSchema.TextContent) result.content().getFirst()).text())
                .contains("http://localhost:8080/in/github-hooks")
                .contains("until its secret is set in the web UI");
        assertThat(
                        jdbc.sql(
                                        "SELECT secret_enc IS NULL FROM sources WHERE slug ="
                                                + " 'github-hooks'")
                                .query(Boolean.class)
                                .single())
                .isTrue();
        assertThat(actions()).contains("source.create mcp");

        // No tool takes a secret: the schema refuses the argument before the tool.
        McpSchema.CallToolResult withASecret =
                client.callTool(
                        request(
                                CreateSourceTool.NAME,
                                Map.of(
                                        "name",
                                        "Other",
                                        "verifier",
                                        "github",
                                        "secret",
                                        "s3cr3t-x")));
        assertThat(withASecret.isError()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM sources").query(Long.class).single())
                .isEqualTo(1);
        assertThat(
                        error(
                                CreateSourceTool.NAME,
                                Map.of(
                                        "name",
                                        "Taken",
                                        "slug",
                                        "github-hooks",
                                        "verifier",
                                        "none")))
                .isEqualTo("slug_taken");
    }

    @Test
    void destinationIsCreatedWithoutHeadersOrASecret() {
        JsonNode destination =
                call(
                        CreateDestinationTool.NAME,
                        Map.of(
                                "name",
                                "Ledger",
                                "url",
                                "http://127.0.0.1:9/ledger",
                                "timeoutMs",
                                5000,
                                "maxConcurrency",
                                3));

        assertThat(destination.get("timeoutMs").asInt()).isEqualTo(5000);
        assertThat(destination.get("maxConcurrency").asInt()).isEqualTo(3);
        assertThat(destination.has("headers")).isFalse();
        assertThat(actions()).contains("destination.create mcp");
        McpSchema.CallToolResult withHeaders =
                client.callTool(
                        request(
                                CreateDestinationTool.NAME,
                                Map.of(
                                        "name",
                                        "Other",
                                        "url",
                                        "http://127.0.0.1:9/other",
                                        "headers",
                                        Map.of("Authorization", "Bearer x"))));
        assertThat(withHeaders.isError()).isTrue();
        assertThat(
                        error(
                                CreateDestinationTool.NAME,
                                Map.of("name", "Bad", "url", "ftp://127.0.0.1/")))
                .isEqualTo("invalid_input");
    }

    @Test
    void connectionIsCreatedAndItsFiltersChangedAsThoseOfTheApi() {
        Source billing = data.source("billing");
        Destination destination = data.destination();
        List<Map<String, Object>> rules =
                List.of(Map.of("path", "$.type", "op", "eq", "value", "invoice.paid"));

        JsonNode created =
                call(
                        CreateConnectionTool.NAME,
                        Map.of(
                                "sourceId",
                                billing.getId(),
                                "destinationId",
                                destination.getId(),
                                "filterRules",
                                rules,
                                "retryPolicy",
                                Map.of("maxAttempts", 3)));

        assertThat(created.at("/filterRules/0/value").asString()).isEqualTo("invoice.paid");
        assertThat(created.at("/retryPolicy/maxAttempts").asInt()).isEqualTo(3);
        String id = created.get("id").asString();

        JsonNode changed =
                call(
                        UpdateFiltersTool.NAME,
                        Map.of(
                                "connectionId",
                                id,
                                "filterRules",
                                List.of(Map.of("header", "X-Event", "op", "exists"))));

        assertThat(changed.get("filterRules")).hasSize(1);
        assertThat(changed.at("/filterRules/0/header").asString()).isEqualTo("X-Event");
        assertThat(changed.at("/retryPolicy/maxAttempts").asInt()).isEqualTo(3);
        assertThat(actions()).contains("connection.create mcp", "connection.update mcp");

        assertThat(
                        error(
                                UpdateFiltersTool.NAME,
                                Map.of(
                                        "connectionId",
                                        id,
                                        "filterRules",
                                        List.of(Map.of("path", "$..all", "op", "eq", "value", 1)))))
                .isEqualTo("invalid_input");
        assertThat(
                        error(
                                UpdateFiltersTool.NAME,
                                Map.of(
                                        "connectionId",
                                        UUID.randomUUID(),
                                        "filterRules",
                                        List.of())))
                .isEqualTo("not_found");
    }

    /**
     * A tool that creates a thing takes what the API takes for it, but its secrets, under the names
     * of the API.
     */
    @Test
    void toolsThatCreateTakeTheFieldsOfTheApiButItsSecrets() {
        assertThat(propertiesOf(CreateSourceTool.NAME))
                .isEqualTo(without(SourceService.FIELDS, "secret"));
        assertThat(propertiesOf(CreateDestinationTool.NAME))
                .isEqualTo(without(DestinationService.FIELDS, "headers", "signingSecret"));
        assertThat(propertiesOf(CreateConnectionTool.NAME))
                .isEqualTo(new TreeSet<>(ConnectionService.FIELDS_OF_A_NEW_ONE));
    }

    private Set<String> propertiesOf(String tool) {
        return new TreeSet<>(
                ToolSchemas.propertiesOf(calls.named(tool).orElseThrow().spec().inputSchema()));
    }

    private static Set<String> without(Set<String> fields, String... secrets) {
        Set<String> kept = new TreeSet<>(fields);
        for (String secret : secrets) {
            assertThat(kept.remove(secret)).as(secret).isTrue();
        }
        return kept;
    }

    private boolean paused(Destination destination) {
        return jdbc.sql("SELECT paused FROM destinations WHERE id = ?")
                .param(destination.getId())
                .query(Boolean.class)
                .single();
    }

    /** What the audit log has, each entry as its action and the type of its actor. */
    private List<String> actions() {
        return jdbc.sql("SELECT action || ' ' || actor_type FROM audit_log ORDER BY at, id")
                .query(String.class)
                .list();
    }

    /** Stores a delivery that failed for good, after one attempt. */
    private UUID failed(Event event, Connection connection) {
        Instant at = Instant.now().minusSeconds(5);
        return jdbc.sql(
                        """
                        INSERT INTO deliveries
                          (event_id, connection_id, destination_id, state, attempt_count,
                           last_status, created_at, updated_at)
                        VALUES (?, ?, ?, 'FAILED', 1, 500, ?, ?)
                        RETURNING id
                        """)
                .params(
                        event.getId(),
                        connection.getId(),
                        connection.getDestination().getId(),
                        at.atOffset(ZoneOffset.UTC),
                        at.atOffset(ZoneOffset.UTC))
                .query(UUID.class)
                .single();
    }

    private JsonNode call(String tool, Map<String, Object> arguments) {
        McpSchema.CallToolResult result = client.callTool(request(tool, arguments));
        assertThat(result.isError()).as("%s: %s", tool, result.content()).isFalse();
        return JSON.valueToTree(result.structuredContent());
    }

    /** The code of the error that the tool answers. */
    private String error(String tool, Map<String, Object> arguments) {
        McpSchema.CallToolResult result = client.callTool(request(tool, arguments));
        assertThat(result.isError()).as(tool).isTrue();
        return JSON.valueToTree(result.structuredContent()).at("/error/code").asString();
    }

    private static McpSchema.CallToolRequest request(String tool, Map<String, Object> arguments) {
        Map<String, Object> asSent = new LinkedHashMap<>();
        arguments.forEach((name, value) ->
                asSent.put(name, value instanceof UUID id ? id.toString() : value));
        return McpSchema.CallToolRequest.builder(tool).arguments(asSent).build();
    }
}
