package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.connections.Connection;
import org.postfly.destinations.Destination;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code bulk_retry}: a dry run changes nothing, and a token retries exactly what the dry run
 * found, for the key that made it and with its arguments, once and within 5 minutes.
 */
@IntegrationTest
class BulkRetryToolTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    @LocalServerPort private int port;

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    private Cookie session;
    private McpSyncClient client;
    private Source billing;
    private Connection toLedger;
    private Destination ledger;
    private Instant now;

    @BeforeEach
    void setUp() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        client = McpClients.handshake(port, TestAdmin.createKey(mvc, session, "read", "write"));
        billing = data.source("billing");
        ledger = data.destination("http://127.0.0.1:9/ledger");
        toLedger = data.connection(billing, ledger);
        now = Instant.now();
        jdbc.sql("DELETE FROM audit_log").update();
    }

    @AfterEach
    void cleanUp() {
        client.close();
        data.deleteEverything();
    }

    @Test
    void dryRunChangesNothingAndSaysWhatItFound() {
        List<UUID> failed = failedAt(toLedger, 3);
        failed(data.connection(billing, data.destination("http://127.0.0.1:9/crm")), now);
        long before = deliveries();

        McpSchema.CallToolResult result = client.callTool(dryRunOf(Map.of()));

        assertThat(result.isError()).isFalse();
        JsonNode dryRun = JSON.valueToTree(result.structuredContent());
        assertThat(dryRun.get("dryRun").asBoolean()).isTrue();
        assertThat(dryRun.get("count").asLong()).isEqualTo(3);
        assertThat(dryRun.get("confirmedCount").asInt()).isEqualTo(3);
        assertThat(dryRun.get("sample"))
                .extracting(row -> row.get("id").asString())
                .containsExactly(
                        failed.get(2).toString(),
                        failed.get(1).toString(),
                        failed.get(0).toString());
        String token = dryRun.get("confirmationToken").asString();
        assertThat(token).startsWith("pfc_").hasSizeGreaterThan(40);
        assertThat(((McpSchema.TextContent) result.content().getFirst()).text())
                .startsWith("A dry run, which changed nothing: 3 failed deliveries to");
        assertThat(deliveries()).isEqualTo(before);
        assertThat(actions()).containsExactly("mcp.tool_call");
        // What is kept of the token is its hash.
        assertThat(
                        jdbc.sql("SELECT token_hash FROM mcp_confirmations")
                                .query(String.class)
                                .single())
                .isEqualTo(BulkRetryTool.hash(token))
                .isNotEqualTo(token);
    }

    @Test
    void dryRunGoesByWhenTheDeliveriesFailed() {
        failed(toLedger, now.minusSeconds(7200));
        UUID within = failed(toLedger, now.minusSeconds(1800));
        failed(toLedger, now.minusSeconds(300));

        JsonNode dryRun =
                call(
                        dryRunOf(
                                Map.of(
                                        "from", now.minusSeconds(3600).toString(),
                                        "to", now.minusSeconds(600).toString())));

        assertThat(dryRun.get("count").asLong()).isEqualTo(1);
        assertThat(dryRun.get("sample"))
                .extracting(row -> row.get("id").asString())
                .containsExactly(within.toString());
    }

    @Test
    void tokenRetriesExactlyWhatTheDryRunFound() {
        List<UUID> failed = failedAt(toLedger, 3);
        String token = tokenOf(dryRunOf(Map.of("from", now.minusSeconds(3600).toString())));
        // One that fails after the dry run, and one of the dry run that is retried meanwhile.
        UUID later = failed(toLedger, now.plusSeconds(1));
        retried(failed.get(0));

        JsonNode done =
                call(confirmationOf(token, Map.of("from", now.minusSeconds(3600).toString())));

        assertThat(done.get("dryRun").asBoolean()).isFalse();
        assertThat(done.get("confirmedCount").asInt()).isEqualTo(3);
        assertThat(done.get("retried").asInt()).isEqualTo(2);
        assertThat(retriesOf(failed.get(1))).isEqualTo(1);
        assertThat(retriesOf(failed.get(2))).isEqualTo(1);
        assertThat(retriesOf(later)).isZero();
        assertThat(actions())
                .containsExactly("mcp.tool_call", "delivery.bulk_retry", "mcp.tool_call");
        assertThat(
                        jdbc.sql(
                                        "SELECT actor_type FROM audit_log"
                                                + " WHERE action = 'delivery.bulk_retry'")
                                .query(String.class)
                                .single())
                .isEqualTo("mcp");
        assertThat(jdbc.sql("SELECT count(*) FROM mcp_confirmations").query(Long.class).single())
                .isZero();
    }

    @Test
    void tokenConfirmsOnce() {
        failedAt(toLedger, 2);
        String token = tokenOf(dryRunOf(Map.of()));
        call(confirmationOf(token, Map.of()));
        long after = deliveries();

        assertThat(error(confirmationOf(token, Map.of()))).isEqualTo("confirmation_invalid");
        assertThat(deliveries()).isEqualTo(after);
    }

    @Test
    void tokenThatIsWrongChangesNothing() {
        failedAt(toLedger, 2);
        tokenOf(dryRunOf(Map.of()));
        long before = deliveries();

        assertThat(error(confirmationOf("pfc_no-such-token", Map.of())))
                .isEqualTo("confirmation_invalid");
        assertThat(deliveries()).isEqualTo(before);
    }

    @Test
    void tokenIsForTheArgumentsOfItsDryRun() {
        failedAt(toLedger, 2);
        Destination crm = data.destination("http://127.0.0.1:9/crm");
        failed(data.connection(billing, crm), now);
        String from = now.minusSeconds(3600).toString();
        long before = deliveries();

        String token = tokenOf(dryRunOf(Map.of("from", from)));
        assertThat(error(confirmationOf(token, Map.of()))).isEqualTo("confirmation_invalid");

        token = tokenOf(dryRunOf(Map.of()));
        Map<String, Object> toTheCrm = new LinkedHashMap<>();
        toTheCrm.put("destinationId", crm.getId().toString());
        toTheCrm.put("confirmationToken", token);
        assertThat(error(request(toTheCrm))).isEqualTo("confirmation_invalid");

        assertThat(deliveries()).isEqualTo(before);
    }

    @Test
    void tokenOfAnotherKeyIsRefusedAndUsedUp() {
        failedAt(toLedger, 2);
        String token = tokenOf(dryRunOf(Map.of()));
        long before = deliveries();

        try (McpSyncClient other =
                McpClients.handshake(port, TestAdmin.createKey(mvc, session, "read", "write"))) {
            McpSchema.CallToolResult refused = other.callTool(confirmationOf(token, Map.of()));
            assertThat(refused.isError()).isTrue();
            assertThat(JSON.valueToTree(refused.structuredContent()).at("/error/code").asString())
                    .isEqualTo("confirmation_invalid");
        }
        assertThat(error(confirmationOf(token, Map.of()))).isEqualTo("confirmation_invalid");
        assertThat(deliveries()).isEqualTo(before);
    }

    @Test
    void tokenThatExpiredIsRefused() {
        failedAt(toLedger, 2);
        String token = tokenOf(dryRunOf(Map.of()));
        jdbc.sql("UPDATE mcp_confirmations SET expires_at = now() - interval '1 second'").update();
        long before = deliveries();

        assertThat(error(confirmationOf(token, Map.of()))).isEqualTo("confirmation_invalid");
        assertThat(deliveries()).isEqualTo(before);
    }

    @Test
    void dryRunThatFindsNothingGivesNoToken() {
        JsonNode dryRun = call(dryRunOf(Map.of()));

        assertThat(dryRun.get("count").asLong()).isZero();
        assertThat(dryRun.get("confirmationToken").isNull()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM mcp_confirmations").query(Long.class).single())
                .isZero();
    }

    @Test
    void dryRunsThatExpiredGoWithTheNextOne() {
        failedAt(toLedger, 1);
        tokenOf(dryRunOf(Map.of()));
        jdbc.sql("UPDATE mcp_confirmations SET expires_at = now() - interval '1 second'").update();

        tokenOf(dryRunOf(Map.of()));

        assertThat(jdbc.sql("SELECT count(*) FROM mcp_confirmations").query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    void keyThatMayOnlyReadMakesNoDryRun() {
        failedAt(toLedger, 1);

        try (McpSyncClient reader =
                McpClients.handshake(port, TestAdmin.createKey(mvc, session, "read"))) {
            McpSchema.CallToolResult refused = reader.callTool(dryRunOf(Map.of()));
            assertThat(JSON.valueToTree(refused.structuredContent()).at("/error/code").asString())
                    .isEqualTo("insufficient_scope");
        }
        assertThat(jdbc.sql("SELECT count(*) FROM mcp_confirmations").query(Long.class).single())
                .isZero();
    }

    private McpSchema.CallToolRequest dryRunOf(Map<String, Object> limits) {
        Map<String, Object> arguments = new LinkedHashMap<>(limits);
        arguments.put("destinationId", ledger.getId().toString());
        return request(arguments);
    }

    private McpSchema.CallToolRequest confirmationOf(String token, Map<String, Object> limits) {
        Map<String, Object> arguments = new LinkedHashMap<>(limits);
        arguments.put("destinationId", ledger.getId().toString());
        arguments.put("confirmationToken", token);
        return request(arguments);
    }

    private static McpSchema.CallToolRequest request(Map<String, Object> arguments) {
        return McpSchema.CallToolRequest.builder(BulkRetryTool.NAME).arguments(arguments).build();
    }

    private String tokenOf(McpSchema.CallToolRequest dryRun) {
        return call(dryRun).get("confirmationToken").asString();
    }

    private JsonNode call(McpSchema.CallToolRequest request) {
        McpSchema.CallToolResult result = client.callTool(request);
        assertThat(result.isError()).as("%s", result.content()).isFalse();
        return JSON.valueToTree(result.structuredContent());
    }

    private String error(McpSchema.CallToolRequest request) {
        McpSchema.CallToolResult result = client.callTool(request);
        assertThat(result.isError()).isTrue();
        return JSON.valueToTree(result.structuredContent()).at("/error/code").asString();
    }

    /** Stores deliveries through the connection that failed a minute apart, the oldest first. */
    private List<UUID> failedAt(Connection connection, int count) {
        List<UUID> failed = new ArrayList<>();
        for (int i = count; i >= 1; i--) {
            failed.add(failed(connection, now.minusSeconds(60L * i)));
        }
        return failed;
    }

    /** Stores a delivery of a new event through the connection that failed for good then. */
    private UUID failed(Connection connection, Instant at) {
        return jdbc.sql(
                        """
                        INSERT INTO deliveries
                          (event_id, connection_id, destination_id, state, attempt_count,
                           last_status, created_at, updated_at)
                        VALUES (?, ?, ?, 'FAILED', 3, 500, ?, ?)
                        RETURNING id
                        """)
                .params(
                        data.event(billing).getId(),
                        connection.getId(),
                        connection.getDestination().getId(),
                        at.minusSeconds(60).atOffset(ZoneOffset.UTC),
                        at.atOffset(ZoneOffset.UTC))
                .query(UUID.class)
                .single();
    }

    /** Stores a retry of the delivery, as the API stores one. */
    private void retried(UUID deliveryId) {
        jdbc.sql(
                        """
                        INSERT INTO deliveries
                          (event_id, connection_id, destination_id, state, origin, replay_of)
                        SELECT event_id, connection_id, destination_id, 'PENDING', 'manual_retry',
                               id
                        FROM deliveries WHERE id = ?
                        """)
                .param(deliveryId)
                .update();
    }

    private long retriesOf(UUID deliveryId) {
        return jdbc.sql("SELECT count(*) FROM deliveries WHERE replay_of = ?")
                .param(deliveryId)
                .query(Long.class)
                .single();
    }

    private long deliveries() {
        return jdbc.sql("SELECT count(*) FROM deliveries").query(Long.class).single();
    }

    private List<String> actions() {
        return jdbc.sql("SELECT action FROM audit_log ORDER BY at, id").query(String.class).list();
    }
}
