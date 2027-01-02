package org.postfly.ai;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A fake of the API of OpenAI on this machine, for the application of {@link AiIntegrationTest}. It
 * starts once and runs until the tests are over. A test says what it answers, and reads what it was
 * sent.
 */
public final class ModelFake {

    /** Where the requests of a chat go, below the base URL. */
    public static final String PATH = "/v1/chat/completions";

    /** The model of the settings. */
    public static final String MODEL = "gpt-test";

    /** The key of the settings, which the fake is sent and which nothing else may have. */
    public static final String KEY = "sk-test-model-key-9Qm2Vx7Lp4Tz";

    private static final WireMockServer SERVER = start();

    private ModelFake() {}

    public static WireMockServer server() {
        return SERVER;
    }

    /** What the fake was sent, the first first. */
    public static List<LoggedRequest> requests() {
        List<LoggedRequest> requests = new ArrayList<>();
        SERVER.getAllServeEvents().reversed().forEach(event -> requests.add(event.getRequest()));
        return requests;
    }

    /** An answer of the API, with this text from the model. */
    public static String answer(String text) {
        ObjectNode answer = JsonNodeFactory.instance.objectNode();
        answer.put("id", "chatcmpl-1")
                .put("object", "chat.completion")
                .put("created", 1767225600)
                .put("model", MODEL + "-2027-01-01");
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
        return JsonMapper.shared().writeValueAsString(answer);
    }

    private static WireMockServer start() {
        WireMockServer server =
                new WireMockServer(
                        WireMockConfiguration.options().dynamicPort().bindAddress("127.0.0.1"));
        server.start();
        return server;
    }

    /** Points the AI features of the application at the fake, with the key of the tests. */
    static final class Settings
            implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.getEnvironment()
                    .getPropertySources()
                    .addFirst(
                            new MapPropertySource(
                                    "the fake of the model",
                                    Map.of(
                                            "postfly.ai.base-url",
                                            "http://127.0.0.1:" + SERVER.port() + "/v1",
                                            // By the name of the variable, which Postfly reads
                                            // as it is.
                                            AiSettings.API_KEY,
                                            KEY)));
        }
    }
}
