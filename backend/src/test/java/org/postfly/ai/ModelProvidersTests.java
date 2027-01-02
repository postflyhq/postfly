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
import java.util.Optional;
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

    /** What the clients asked of their guards, which limit nothing unless a test says so. */
    private static Recording guards;

    /** Guards that note what they are asked, in order, and limit what a test tells them to. */
    private static final class Recording implements AiGuards {

        final List<String> asked = new ArrayList<>();
        final List<AiOutcome> outcomes = new ArrayList<>();
        boolean admits = true;
        int reservations = Integer.MAX_VALUE;
        @Nullable RuntimeException fault;

        @Override
        public void admit(AiFeature feature) {
            asked.add("admit " + feature.value());
            if (!admits) {
                throw new AiException(Reason.FEATURE_LIMIT, null, Duration.ofSeconds(3));
            }
        }

        @Override
        public void reserve() {
            asked.add("reserve");
            if (fault != null) {
                throw fault;
            }
            if (reservations-- <= 0) {
                throw new AiException(Reason.DAILY_LIMIT);
            }
        }

        @Override
        public void over(AiFeature feature, AiPrompt prompt, AiOutcome outcome) {
            assertThat(prompt).isSameAs(PROMPT);
            assertThat(outcome.duration()).isPositive();
            asked.add(
                    "over %s %s %d %s %s"
                            .formatted(
                                    feature.value(),
                                    outcome.result(),
                                    outcome.requests(),
                                    outcome.inputTokens(),
                                    outcome.outputTokens()));
            outcomes.add(outcome);
        }
    }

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
        // The first request of an SDK loads its classes, which takes longer than the timeout of
        // the test of the timeout on a machine that is busy.
        guards = new Recording();
        for (Fake fake : Fake.values()) {
            answer(fake, 200, fake.answer("{\"ok\": true, \"reply\": \"pong\"}"));
            client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA);
        }
    }

    @AfterAll
    static void stopTheFakes() {
        server.stop();
    }

    @BeforeEach
    void forgetEverything() {
        server.resetAll();
        guards = new Recording();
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
        assertThat(guards.asked).containsExactly("admit test", "reserve", "over test ok 1 12 5");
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
        assertThat(guards.asked)
                .containsExactly(
                        "admit test", "reserve", "reserve", "over test invalid_answer 2 24 10");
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
        assertThat(guards.asked)
                .containsExactly("admit test", "reserve", "reserve", "over test ok 2 24 10");
    }

    /** An answer that fits its schema and fails the check of its feature is asked for again. */
    @ParameterizedTest
    @EnumSource(Fake.class)
    void answerThatFailsTheCheckIsAskedForOnceMoreWithTheWordsOfTheCheck(Fake fake) {
        server.stubFor(
                post(urlPathEqualTo(fake.path))
                        .inScenario("checked")
                        .whenScenarioStateIs(Scenario.STARTED)
                        .willReturn(json(200, fake.answer("{\"ok\": false, \"reply\": \"pang\"}")))
                        .willSetStateTo("asked"));
        server.stubFor(
                post(urlPathEqualTo(fake.path))
                        .inScenario("checked")
                        .whenScenarioStateIs("asked")
                        .willReturn(json(200, fake.answer("{\"ok\": true, \"reply\": \"pong\"}"))));
        Check check = new Check();

        AiAnswer answer = client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA, check);

        assertThat(answer.value().get("reply").stringValue()).isEqualTo("pong");
        assertThat(answer.requests()).isEqualTo(2);
        assertThat(check.checked).containsExactly("pang", "pong");
        List<LoggedRequest> requests = requests(fake);
        assertThat(requests).hasSize(2);
        assertThat(fake.user(JSON.readTree(requests.get(0).getBodyAsString())))
                .isEqualTo(PROMPT.user());
        assertThat(fake.user(JSON.readTree(requests.get(1).getBodyAsString())))
                .isEqualTo(Check.AGAIN.user());
        // One question, noted once, by its first prompt.
        assertThat(guards.asked)
                .containsExactly("admit test", "reserve", "reserve", "over test ok 2 24 10");
    }

    @ParameterizedTest
    @EnumSource(Fake.class)
    void answerThatFailsTheCheckTwiceIsRefused(Fake fake) {
        answer(fake, 200, fake.answer("{\"ok\": false, \"reply\": \"pang\"}"));
        Check check = new Check();

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA, check))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.INVALID_ANSWER));
        assertThat(requests(fake)).hasSize(DefaultAiClient.MOST_REQUESTS);
        assertThat(check.checked).containsExactly("pang", "pang");
        assertThat(check.askedAgain).isEqualTo(1);
        assertThat(guards.asked)
                .containsExactly(
                        "admit test", "reserve", "reserve", "over test invalid_answer 2 24 10");
    }

    /** Takes an answer that is ok, and asks again with a prompt of its own. */
    private static final class Check implements AnswerCheck {

        static final AiPrompt AGAIN =
                new AiPrompt("test.v1", PROMPT.system(), "Your reply was not ok. Say pong.");

        final List<String> checked = new ArrayList<>();
        int askedAgain;

        @Override
        public Optional<String> problemOf(JsonNode answer) {
            checked.add(answer.get("reply").stringValue());
            return answer.get("ok").booleanValue()
                    ? Optional.empty()
                    : Optional.of("It is not ok.");
        }

        @Override
        public AiPrompt again(AiPrompt asked, JsonNode answer, String problem) {
            assertThat(asked).isSameAs(PROMPT);
            assertThat(problem).isEqualTo("It is not ok.");
            askedAgain++;
            return AGAIN;
        }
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

        assertThatThrownBy(() ->
                        client(fake, KEY, server.port(), 1_000)
                                .generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class, e -> assertThat(e.reason()).isEqualTo(Reason.TIMEOUT));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        assertThat(requests(fake)).hasSize(1);
        assertThat(guards.asked)
                .containsExactly("admit test", "reserve", "over test timeout 1 null null");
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
        assertThat(guards.asked).last().isEqualTo("over test rate_limited 1 null null");
        assertThat(guards.outcomes.getFirst().status()).isEqualTo(429);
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
        assertThat(guards.asked).last().isEqualTo("over test refused 1 null null");
        assertThat(guards.outcomes.getFirst().status()).isEqualTo(401);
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
        assertThat(guards.asked).last().isEqualTo("over test unreachable 1 null null");
    }

    /** A feature that asked too often sends nothing, and is noted as held back. */
    @ParameterizedTest
    @EnumSource(Fake.class)
    void featureThatItsLimitHoldsBackAsksNothing(Fake fake) {
        answer(fake, 200, fake.answer("{\"ok\": true, \"reply\": \"pong\"}"));
        guards.admits = false;

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> {
                            assertThat(e.reason()).isEqualTo(Reason.FEATURE_LIMIT);
                            assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(3));
                        })
                .hasMessage("This AI feature has too many requests right now.");
        assertThat(requests(fake)).isEmpty();
        assertThat(guards.asked)
                .containsExactly("admit test", "over test feature_limit 0 null null");
    }

    /**
     * Each request takes a place of the daily limit, the one that is tried again too. When there is
     * none left for it, it does not go, and what the first one cost is noted.
     */
    @ParameterizedTest
    @EnumSource(Fake.class)
    void requestThatIsTriedAgainNeedsAPlaceOfTheDailyLimitToo(Fake fake) {
        answer(fake, 200, fake.answer("not JSON"));
        guards.reservations = 1;

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> assertThat(e.reason()).isEqualTo(Reason.DAILY_LIMIT))
                .hasMessage("The daily AI limit is reached.");
        assertThat(requests(fake)).hasSize(1);
        assertThat(guards.asked)
                .containsExactly(
                        "admit test", "reserve", "reserve", "over test daily_limit 1 12 5");
    }

    /** A fault of Postfly is noted too, as an error, and goes on as it was. */
    @ParameterizedTest
    @EnumSource(Fake.class)
    void faultOnTheWayIsNotedAsAnError(Fake fake) {
        IllegalStateException fault = new IllegalStateException("The database is gone");
        guards.fault = fault;

        assertThatThrownBy(() -> client(fake, KEY).generate(AiFeature.TEST, PROMPT, SCHEMA))
                .isSameAs(fault);
        assertThat(requests(fake)).isEmpty();
        assertThat(guards.asked)
                .containsExactly("admit test", "reserve", "over test error 0 null null");
        assertThat(guards.outcomes.getFirst().fault()).isTrue();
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
        return client(fake, key, port, 10_000);
    }

    private static DefaultAiClient client(
            Fake fake, @Nullable String key, int port, int timeoutMs) {
        Map<String, @Nullable String> set = new HashMap<>();
        set.put(AiSettings.ENABLED, "true");
        set.put(AiSettings.PROVIDER, fake.provider);
        set.put(AiSettings.BASE_URL, "http://127.0.0.1:" + port + fake.basePath);
        set.put(AiSettings.MODEL, fake.model);
        set.put(AiSettings.TIMEOUT_MS, Integer.toString(timeoutMs));
        AiSettings settings = AiSettings.parse(set);
        return new DefaultAiClient(
                new ModelCall(AiConfig.chatModel(settings, key)), settings.model(), guards);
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
