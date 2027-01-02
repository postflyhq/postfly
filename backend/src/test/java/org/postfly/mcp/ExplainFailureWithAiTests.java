package org.postfly.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code explain_failure} with {@code withAi}, called by a client of the MCP Java SDK with a key
 * that may only read, against the fake of the model: the explanation of the API, with the words of
 * the model under {@code untrustedPayload}, and asked for once.
 */
@AiIntegrationTest
class ExplainFailureWithAiTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    private static final String EXPLAINED =
            """
            {"summary": "The destination refused the attempt with 401.",
             "likelyCause": "Its token has expired.",
             "suggestedFixes": ["Set a new token."],
             "confidence": "medium"}
            """;

    @LocalServerPort private int port;

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private AuditEntryRepository entries;

    private McpSyncClient client;

    @BeforeEach
    void setUp() {
        data.deleteEverything();
        ModelFake.server().resetAll();
        ModelFake.server()
                .stubFor(
                        post(urlPathEqualTo(ModelFake.PATH))
                                .willReturn(
                                        aResponse()
                                                .withStatus(200)
                                                .withHeader("Content-Type", "application/json")
                                                .withBody(ModelFake.answer(EXPLAINED))));
        Cookie session = TestAdmin.setUp(mvc);
        client = McpClients.handshake(port, TestAdmin.createKey(mvc, session, "read"));
    }

    @AfterEach
    void cleanUp() {
        client.close();
        data.deleteEverything();
    }

    @Test
    void modelExplainsTheFailureOnceForItsAttempts() {
        UUID delivery =
                data.failedDelivery(
                        data.connection(data.source("billing-mcp"), data.destination()), 401);

        JsonNode first = explain(delivery);

        JsonNode explained = first.get("aiExplanation");
        assertThat(explained.propertyNames())
                .containsExactly(
                        "attemptCount",
                        "confidence",
                        "cached",
                        "createdAt",
                        "model",
                        "untrustedPayload");
        assertThat(explained.get("attemptCount").intValue()).isEqualTo(1);
        assertThat(explained.get("confidence").stringValue()).isEqualTo("medium");
        assertThat(explained.get("cached").booleanValue()).isFalse();
        assertThat(explained.get("model").stringValue()).isEqualTo("gpt-test-2027-01-01");
        assertThat(explained.get("untrustedPayload"))
                .isEqualTo(
                        JSON.readTree(
                                """
                                {"summary": "The destination refused the attempt with 401.",
                                 "likelyCause": "Its token has expired.",
                                 "suggestedFixes": ["Set a new token."]}
                                """));
        assertThat(first.get("diagnosis").get("category").stringValue()).isEqualTo("auth_rejected");

        JsonNode again = explain(delivery).get("aiExplanation");

        assertThat(again.get("cached").booleanValue()).isTrue();
        assertThat(again.get("untrustedPayload")).isEqualTo(explained.get("untrustedPayload"));
        assertThat(ModelFake.requests()).hasSize(1);
        // The question is noted once, by the agent that asked it.
        List<AuditEntry> asked =
                entries.findAll().stream()
                        .filter(entry -> entry.getAction().equals("ai.request"))
                        .toList();
        assertThat(asked).hasSize(1);
        assertThat(asked.getFirst().getActorType()).isEqualTo("mcp");
        assertThat(asked.getFirst().getDetails().get("feature").stringValue())
                .isEqualTo("failure_explanation");
    }

    private JsonNode explain(UUID delivery) {
        McpSchema.CallToolResult result =
                client.callTool(
                        McpSchema.CallToolRequest.builder(ExplainFailureTool.NAME)
                                .arguments(
                                        Map.of(
                                                ExplainFailureTool.DELIVERY_ID,
                                                delivery.toString(),
                                                ExplainFailureTool.WITH_AI,
                                                true))
                                .build());
        assertThat(result.isError()).as("%s", result.content()).isFalse();
        String summary = ((McpSchema.TextContent) result.content().getFirst()).text();
        // The words of the model are data, and the summary in a line has none of them.
        assertThat(summary)
                .doesNotContain("The destination refused the attempt")
                .doesNotContain("Its token has expired")
                .doesNotContain("Set a new token");
        return JSON.valueToTree(result.structuredContent());
    }
}
