package org.postfly.ai;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.postfly.ai.AiException.Reason;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The client against fakes of the APIs of OpenAI and of Anthropic, on this machine: what it sends,
 * and what it makes of what they answer.
 */
class ModelProvidersTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    private static final String KEY = "sk-test-4Kp8zQ2wX9";

    private static final AnswerSchema SCHEMA =
            AnswerSchema.of(
                    """
                    {"type": "object",
                     "properties": {"ok": {"type": "boolean"}, "reply": {"type": "string"}},
                     "required": ["ok", "reply"], "additionalProperties": false}
                    """);

    private static final AiPrompt PROMPT =
            new AiPrompt(
                    "test.v1",
                    "Answer with {\"ok\": true}, as the schema says.",
                    UserContent.builder()
                            .text("Say pong.")
                            .data(
                                    "event",
                                    JsonNodeFactory.instance.objectNode().put("note", "{braces}"))
                            .build());

    private static WireMockServer server;

    /** The fakes, with what each API answers and how it has the parts of a request. */
    enum Fake {
        OPENAI("openai", "/v1/chat/completions", "/v1", "gpt-test"),
        ANTHROPIC("anthropic", "/v1/messages", "", "claude-test");

        final String provider;
        final String path;
        final String basePath;
        final String model;

        Fake(String provider, String path, String basePath, String model) {
            this.provider = provider;
            this.path = path;
            this.basePath = basePath;
            this.model = model;
        }

        String answer(String text) {
            ObjectNode answer = JsonNodeFactory.instance.objectNode();
            if (this == OPENAI) {
                answer.put("id", "chatcmpl-1")
                        .put("object", "chat.completion")
                        .put("created", 1767225600)
                        .put("model", model + "-2027-01-01");
                ObjectNode choice = answer.putArray("choices").addObject();
                choice.put("index", 0).put("finish_reason", "stop").putNull("logprobs");
                choice.putObject("message")
                        .put("role", "assistant")
                        .put("content", text)
                        .putNull("refusal");
                answer.putObject("usage")
                        .put("prompt_tokens", 12)
                        .put("completion_tokens", 5)
                        .put("total_tokens", 17);
            } else {
                answer.put("id", "msg_1")
                        .put("type", "message")
                        .put("role", "assistant")
                        .put("model", model + "-2027-01-01")
                        .put("stop_reason", "end_turn")
                        .putNull("stop_sequence");
                answer.putArray("content").addObject().put("type", "text").put("text", text);
                answer.putObject("usage").put("input_tokens", 12).put("output_tokens", 5);
            }
            return JSON.writeValueAsString(answer);
        }

        String system(JsonNode request) {
            if (this == OPENAI) {
                return textOf(request.get("messages").get(0), "system");
            }
            JsonNode system = request.get("system");
            return system.isString() ? system.stringValue() : joined(system);
        }

        String user(JsonNode request) {
            JsonNode messages = request.get("messages");
            return textOf(messages.get(messages.size() - 1), "user");
        }

        JsonNode schema(JsonNode request) {
            if (this == OPENAI) {
                assertThat(request.at("/response_format/type").stringValue())
                        .isEqualTo("json_schema");
                return request.at("/response_format/json_schema/schema");
            }
            assertThat(request.at("/output_config/format/type").stringValue())
                    .isEqualTo("json_schema");
            return request.at("/output_config/format/schema");
        }

        /**
         * The key, which both send as a bearer token: Anthropic's API takes its keys so, and {@code
         * x-api-key} as the older way.
         */
        @Nullable String key(LoggedRequest request) {
            String authorization = request.getHeader("Authorization");
            assertThat(request.containsHeader("x-api-key")).isFalse();
            return authorization == null ? null : authorization.replaceFirst("^Bearer ", "");
        }

        private static String textOf(JsonNode message, String role) {
            assertThat(message.get("role").stringValue()).isEqualTo(role);
            JsonNode content = message.get("content");
            return content.isString() ? content.stringValue() : joined(content);
        }

        private static String joined(JsonNode blocks) {
            StringBuilder text = new StringBuilder();
            blocks.values().forEach(block -> text.append(block.get("text").stringValue()));
            return text.toString();
        }
    }

    @BeforeAll
    static void startTheFakes() {
        server =
                new WireMockServer(
                        WireMockConfiguration.options().dynamicPort().bindAddress("127.0.0.1"));
        server.start();
    }

    @AfterAll
    static void stopTheFakes() {
        server.stop();
    }

    @BeforeEach
    void forgetEverything() {
        server.resetAll();
    }

    @ParameterizedTest
    @EnumSource(Fake.class)
    void structuredAnswerIsTakenAndTheRequestIsAsThePromptHasIt(Fake fake) {
        answer(fake, 200, fake.answer("{\"ok\": true, \"reply\": \"pong\"}"));

        AiAnswer answer = client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA);

        assertThat(answer.value()).isEqualTo(JSON.readTree("{\"ok\": true, \"reply\": \"pong\"}"));
        assertThat(answer.model()).isEqualTo(fake.model + "-2027-01-01");
        assertThat(answer.requests()).isEqualTo(1);
        assertThat(answer.inputTokens()).isEqualTo(12);
        assertThat(answer.outputTokens()).isEqualTo(5);
        assertThat(answer.duration()).isPositive();
        List<LoggedRequest> requests = requests(fake);
        assertThat(requests).hasSize(1);
        JsonNode sent = JSON.readTree(requests.getFirst().getBodyAsString());
        // What was sent is the prompt, byte for byte, and no template of it.
        assertThat(fake.system(sent)).isEqualTo(PROMPT.system());
        assertThat(fake.user(sent)).isEqualTo(PROMPT.user()).contains("{braces}");
        assertThat(fake.schema(sent)).isEqualTo(JSON.readTree(SCHEMA.json()));
        assertThat(sent.get("model").stringValue()).isEqualTo(fake.model);
        assertThat(fake.key(requests.getFirst())).isEqualTo(KEY);
    }

    @ParameterizedTest
    @EnumSource(Fake.class)
    void answerThatIsNoJsonIsAskedForOnceMoreAndThenRefused(Fake fake) {
        answer(fake, 200, fake.answer("Sure! Here is your JSON: {\"ok\": true"));

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.INVALID_ANSWER))
                .hasMessage("The model returned an invalid answer.");
        assertThat(requests(fake)).hasSize(DefaultAiClient.MOST_REQUESTS);
        assertThat(requests(fake).get(1).getBodyAsString())
                .isEqualTo(requests(fake).get(0).getBodyAsString());
    }

    @ParameterizedTest
    @EnumSource(Fake.class)
    void answerThatDoesNotFitTheSchemaIsAskedForOnceMore(Fake fake) {
        server.stubFor(
                post(urlPathEqualTo(fake.path))
                        .inScenario("again")
                        .whenScenarioStateIs(Scenario.STARTED)
                        .willReturn(json(200, fake.answer("{\"ok\": \"yes\"}")))
                        .willSetStateTo("asked"));
        server.stubFor(
                post(urlPathEqualTo(fake.path))
                        .inScenario("again")
                        .whenScenarioStateIs("asked")
                        .willReturn(
                                json(
                                        200,
                                        fake.answer(
                                                "```json\n"
                                                        + "{\"ok\": true, \"reply\": \"pong\"}\n"
                                                        + "```"))));

        AiAnswer answer = client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA);

        assertThat(answer.value().get("reply").stringValue()).isEqualTo("pong");
        assertThat(answer.requests()).isEqualTo(2);
        assertThat(answer.inputTokens()).isEqualTo(24);
    }

    /** No answer within the timeout of the settings. The SDK tries nothing again. */
    @ParameterizedTest
    @EnumSource(Fake.class)
    void answerThatTakesLongerThanTheTimeoutIsNoAnswer(Fake fake) {
        server.stubFor(
                post(urlPathEqualTo(fake.path))
                        .willReturn(
                                json(200, fake.answer("{\"ok\": true, \"reply\": \"late\"}"))
                                        .withFixedDelay(4_000)));
        long start = System.nanoTime();

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class, e -> assertThat(e.reason()).isEqualTo(Reason.TIMEOUT));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        assertThat(requests(fake)).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(Fake.class)
    void tooManyRequestsAreSaidWithTheWaitOfTheProvider(Fake fake) {
        server.stubFor(
                post(urlPathEqualTo(fake.path))
                        .willReturn(
                                json(429, error(fake, "rate_limit_error", "Slow down."))
                                        .withHeader("retry-after", "7")));

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> {
                            assertThat(e.reason()).isEqualTo(Reason.RATE_LIMITED);
                            assertThat(e.status()).isEqualTo(429);
                            assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(7));
                        });
        assertThat(requests(fake)).hasSize(1);
    }

    /** The words of the provider are not kept: they can repeat a part of the key. */
    @ParameterizedTest
    @EnumSource(Fake.class)
    void refusalOfTheProviderIsSaidInWordsOfPostfly(Fake fake) {
        server.stubFor(
                post(urlPathEqualTo(fake.path))
                        .willReturn(
                                json(
                                        401,
                                        error(
                                                fake,
                                                "authentication_error",
                                                "Incorrect API key provided: sk-test-4Kp8****"))));

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> {
                            assertThat(e.reason()).isEqualTo(Reason.REFUSED);
                            assertThat(e.status()).isEqualTo(401);
                            assertThat(e.getCause()).isNull();
                        })
                .hasMessage("The AI provider refused the request.");
    }

    @ParameterizedTest
    @EnumSource(Fake.class)
    void providerThatIsNotThereIsUnreachable(Fake fake) throws IOException {
        int closed;
        try (ServerSocket socket = new ServerSocket(0)) {
            closed = socket.getLocalPort();
        }

        assertThatThrownBy(() -> client(fake, KEY, closed).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.UNREACHABLE))
                .hasMessage("The AI provider is unreachable.");
    }

    /** A server of one's own, such as Ollama, takes no key, and is sent none. */
    @ParameterizedTest
    @EnumSource(value = Fake.class, names = "OPENAI")
    void openAiWithoutAKeySendsNone(Fake fake) {
        answer(fake, 200, fake.answer("{\"ok\": true, \"reply\": \"pong\"}"));

        client(fake, null).generate(AiFeature.TEST, PROMPT, SCHEMA);

        assertThat(requests(fake).getFirst().containsHeader("Authorization")).isFalse();
    }

    private static DefaultAiClient client(Fake fake, @Nullable String key) {
        return client(fake, key, server.port());
    }

    private static DefaultAiClient client(Fake fake, @Nullable String key, int port) {
        Map<String, @Nullable String> set = new HashMap<>();
        set.put(AiSettings.ENABLED, "true");
        set.put(AiSettings.PROVIDER, fake.provider);
        set.put(AiSettings.BASE_URL, "http://127.0.0.1:" + port + fake.basePath);
        set.put(AiSettings.MODEL, fake.model);
        set.put(AiSettings.TIMEOUT_MS, "1000");
        AiSettings settings = AiSettings.parse(set);
        return new DefaultAiClient(
                new ModelCall(AiConfig.chatModel(settings, key)), settings.model());
    }

    private static void answer(Fake fake, int status, String body) {
        server.stubFor(post(urlPathEqualTo(fake.path)).willReturn(json(status, body)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(
            int status, String body) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    private static String error(Fake fake, String type, String message) {
        ObjectNode error = JsonNodeFactory.instance.objectNode();
        if (fake == Fake.ANTHROPIC) {
            error.put("type", "error");
        }
        error.putObject("error").put("type", type).put("message", message);
        return JSON.writeValueAsString(error);
    }

    private static List<LoggedRequest> requests(Fake fake) {
        List<LoggedRequest> requests = new ArrayList<>();
        server.getAllServeEvents()
                .reversed()
                .forEach(event -> {
                    if (event.getRequest().getUrl().startsWith(fake.path)) {
                        requests.add(event.getRequest());
                    }
                });
        return requests;
    }
}
