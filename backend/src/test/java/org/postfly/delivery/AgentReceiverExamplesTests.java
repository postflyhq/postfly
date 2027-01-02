package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.postfly.IntegrationTest;
import org.postfly.TestData;
import org.postfly.common.Header;
import org.postfly.common.JsonFields;
import org.postfly.connections.Connection;
import org.postfly.crypto.SecretCipher;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationRepository;
import org.postfly.events.Event;
import org.postfly.instance.PublicUrl;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * The receivers of the skill that hand a delivery to an AI agent ({@code skills/postfly/examples}),
 * each run as a program of its language against the Postfly of the tests. Postfly sends them
 * deliveries as to a destination that acknowledges later, and they acknowledge each one at its
 * address when their agent is done: here a command that reads the body and fails when the body says
 * so.
 *
 * <p>A receiver whose language is not on this machine, or not in the version that the receiver
 * needs, is left out, but on CI, as in {@link ReceiverExamplesTests}.
 */
@IntegrationTest
class AgentReceiverExamplesTests {

    private static final String SECRET = "whsec_agent_4Kp8sVd2";

    /** The agent: it reads the body, says what it did, and fails when the body says so. */
    private static final String AGENT =
            "body=$(cat); case \"$body\" in *fail*) echo 'The model did not answer.' >&2; exit 3;;"
                    + " esac; echo 'Triaged the issue.'";

    private static final Duration IN_TIME = Duration.ofSeconds(30);

    /** The body of an acknowledgement in the skill, in a code span. */
    private static final Pattern ACK_BODY = Pattern.compile("`(\\{\"status\".*?\\})`");

    enum Example {
        TYPESCRIPT(
                "agent-receiver.mts",
                "node",
                "-e",
                "process.exit(Number(process.versions.node.split('.')[0]) >= 24 ? 0 : 1)"),
        PYTHON(
                "agent_receiver.py",
                "python3",
                "-c",
                "import sys; sys.exit(sys.version_info < (3, 10))");

        final String file;

        /** The program that runs the receiver, and that succeeds with the check. */
        final String program;

        /** A command that succeeds when the language is here, in the version that it needs. */
        final List<String> check;

        Example(String file, String program, String... check) {
            this.file = file;
            this.program = program;
            this.check = new ArrayList<>(List.of(program));
            this.check.addAll(List.of(check));
        }
    }

    @LocalServerPort private int port;

    @Autowired private DeliveryRepository deliveries;

    @Autowired private DeliveryAttemptRepository attempts;

    @Autowired private DeliverySender sender;

    @Autowired private AttemptRecorder recorder;

    @Autowired private DeliveryMetrics metrics;

    @Autowired private Clock clock;

    @Autowired private DestinationRepository destinations;

    @Autowired private SecretCipher cipher;

    @Autowired private TestData data;

    @Autowired private JdbcClient jdbc;

    @Autowired private RedeliveryService redelivery;

    private final List<Process> started = new ArrayList<>();

    @AfterEach
    void cleanUp() throws InterruptedException {
        for (Process receiver : started) {
            receiver.descendants().forEach(ProcessHandle::destroy);
            receiver.destroy();
            receiver.waitFor();
        }
        data.deleteEverything();
    }

    @ParameterizedTest
    @EnumSource(Example.class)
    void agentsWorkIsAcknowledgedAndWorkThatFailedIsTriedAgain(Example example) throws Exception {
        Receiver receiver = start(example);
        Source source = data.source("agent-" + UUID.randomUUID());
        Destination destination = data.destination("http://127.0.0.1:" + receiver.port() + "/");
        destination.setAsyncAck(true);
        destination.setSigningSecret(cipher.encrypt(SECRET));
        destinations.saveAndFlush(destination);
        Connection connection = data.connection(source, destination);
        AttemptRunner runner =
                new AttemptRunner(
                        deliveries,
                        sender,
                        recorder,
                        metrics,
                        clock,
                        PublicUrl.parse("http://127.0.0.1:" + port),
                        () -> 0.5);

        // Work that the agent does.
        UUID done = delivery(source, connection, "{\"issue\": \"The button does nothing.\"}");
        runner.run(data.claim(done));
        await(
                receiver,
                () -> stateOf(done) == DeliveryState.SUCCEEDED,
                () -> "it is acknowledged, and not as " + ackOf(done));
        DeliveryAttempt first = attempts.findByNumber(done, 1).orElseThrow();
        assertThat(first.getStatusCode()).as("the answer that took it").isEqualTo(202);
        assertThat(first.getAckStatus()).isEqualTo("succeeded");
        assertThat(first.getAckMessage()).isEqualTo("Triaged the issue.");

        // Sent again, as when the acknowledgement got lost: the agent does not run again.
        makeDue(done);
        runner.run(data.claim(done));
        assertThat(stateOf(done)).isEqualTo(DeliveryState.SUCCEEDED);
        assertThat(deliveries.findById(done).orElseThrow().getLastStatus()).isEqualTo(200);
        assertThat(receiver.lines("agent succeeded for ")).hasSize(1);

        // A replay, such as after a change to what the agent is told, runs it again.
        UUID event = deliveries.findById(done).orElseThrow().getEvent().getId();
        UUID replayed =
                redelivery
                        .replay(
                                event,
                                JsonFields.ofOptional(null, RedeliveryService.FIELDS_OF_A_REPLAY))
                        .orElseThrow()
                        .getFirst()
                        .id();
        runner.run(data.claim(replayed));
        await(
                receiver,
                () -> stateOf(replayed) == DeliveryState.SUCCEEDED,
                () -> "the replay is acknowledged, and not as " + ackOf(replayed));
        assertThat(receiver.lines("agent succeeded for ")).hasSize(2);

        // Work that fails is tried again: the next attempt runs the agent again, and is
        // acknowledged with the token of that attempt.
        UUID failing = delivery(source, connection, "{\"issue\": \"fail\"}");
        runner.run(data.claim(failing));
        await(receiver, () -> stateOf(failing) == DeliveryState.RETRYING, () -> "it failed");
        DeliveryAttempt failed = attempts.findByNumber(failing, 1).orElseThrow();
        assertThat(failed.getAckStatus()).isEqualTo("failed");
        assertThat(failed.getAckMessage()).isEqualTo("The model did not answer.");
        makeDue(failing);
        runner.run(data.claim(failing));
        await(
                receiver,
                () -> "failed".equals(ackStatusOf(failing, 2)),
                () -> "the next attempt is acknowledged too");
        assertThat(stateOf(failing)).isEqualTo(DeliveryState.RETRYING);
        assertThat(receiver.lines("agent failed for ")).hasSize(2);
    }

    @ParameterizedTest
    @EnumSource(Example.class)
    void acknowledgementGoesToPostflyAndNowhereElse(Example example) throws Exception {
        Receiver receiver = start(example);
        byte[] body = "{\"issue\": \"Elsewhere.\"}".getBytes(StandardCharsets.UTF_8);
        List<Header> elsewhere =
                List.of(
                        new Header("Content-Type", "application/json"),
                        new Header(OutboundHeaders.DELIVERY_ID, UUID.randomUUID().toString()),
                        new Header(
                                OutboundHeaders.ACK_URL,
                                "http://127.0.0.1:" + port + "0/ack/" + UUID.randomUUID()),
                        new Header(OutboundHeaders.ACK_TOKEN, AckToken.create().value()),
                        new Header(
                                OutboundHeaders.SIGNATURE,
                                DeliverySignature.of(
                                        SECRET.getBytes(StandardCharsets.UTF_8),
                                        Instant.now(),
                                        body)));

        assertThat(receiver.send(elsewhere, body)).as("to another address").isEqualTo(400);
        assertThat(receiver.send(elsewhere.subList(0, 4), body)).as("unsigned").isEqualTo(401);
        Thread.sleep(500);
        assertThat(receiver.lines("agent ")).as("the agent never ran").isEmpty();
    }

    /** The skill says what a receiver for an agent gets, sends and goes by, as Postfly does. */
    @Test
    void skillSaysWhatAReceiverForAnAgentGetsAndSends() throws IOException {
        Path skill = ReceiverExamplesTests.EXAMPLES.resolveSibling("SKILL.md");
        assumeTrue(Files.exists(skill), "skills/postfly is not next to the backend folder");
        String text = Files.readString(skill);
        int start = text.indexOf("\n## Triggering an AI agent\n");
        assertThat(start).as("the section of an agent").isNotNegative();
        String section = text.substring(start, text.indexOf("\n## ", start + 1));
        String prose = section.replaceAll("\\s+", " ");
        List<AckService.Ack> bodies = new ArrayList<>();
        Matcher body = ACK_BODY.matcher(section);
        while (body.find()) {
            bodies.add(AckService.read(JsonMapper.builder().build().readTree(body.group(1))));
        }

        assertThat(prose)
                .contains("`" + OutboundHeaders.ACK_URL + "`")
                .contains("`" + OutboundHeaders.ACK_TOKEN + "`")
                .contains("once for each `" + OutboundHeaders.DELIVERY_ID + "`")
                .contains("not for each `" + OutboundHeaders.IDEMPOTENCY_KEY + "`")
                .contains("up to " + AckService.MESSAGE_MAX + " characters")
                .contains(
                        "for %d minutes"
                                .formatted(
                                        new Destination("a", "http://127.0.0.1")
                                                        .getAckTimeoutSeconds()
                                                / 60));
        assertThat(bodies)
                .containsExactly(
                        new AckService.Ack(AckStatus.SUCCEEDED, "...", false),
                        new AckService.Ack(AckStatus.FAILED, null, true));
        for (Example example : Example.values()) {
            assertThat(section).contains("(examples/" + example.file + ")");
        }
    }

    /** A receiver that runs, and what it wrote. */
    private record Receiver(int port, List<String> output) {

        List<String> lines(String start) {
            return output.stream().filter(line -> line.startsWith(start)).toList();
        }

        /**
         * A client of the JDK for each request. The Python receivers answer as HTTP/1.0 and close
         * the connection after the answer, with no header that says so. A client that the requests
         * share keeps such a connection for the next request, which now and then goes out on it
         * after it closed and gets no answer: 16 of 20,000 requests in a row on a Mac, none with a
         * client each.
         */
        int send(List<Header> headers, byte[] body) throws IOException, InterruptedException {
            HttpRequest.Builder request =
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/"))
                            .timeout(Duration.ofSeconds(10))
                            .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            for (Header header : headers) {
                request.header(header.name(), header.value());
            }
            try (HttpClient client =
                    HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
                return client.send(request.build(), HttpResponse.BodyHandlers.discarding())
                        .statusCode();
            }
        }
    }

    private Receiver start(Example example) throws Exception {
        assumeTrue(
                ReceiverExamplesTests.runsHere(example.check) || System.getenv("CI") != null,
                "The language of " + example.file + " is not on this machine, or too old");
        assertThat(ReceiverExamplesTests.EXAMPLES.resolve(example.file)).exists();
        int receiverPort = ReceiverExamplesTests.freePort();
        ProcessBuilder builder = new ProcessBuilder(example.program, example.file);
        builder.directory(ReceiverExamplesTests.EXAMPLES.toFile());
        builder.environment().put("PORT", Integer.toString(receiverPort));
        builder.environment().put("POSTFLY_SIGNING_SECRET", SECRET);
        builder.environment().put("POSTFLY_URL", "http://127.0.0.1:" + port + "/");
        builder.environment().put("AGENT_COMMAND", AGENT);
        builder.redirectErrorStream(true);
        List<String> output = new CopyOnWriteArrayList<>();
        Process receiver = builder.start();
        started.add(receiver);
        Thread.ofVirtual().start(() -> ReceiverExamplesTests.collect(receiver, output));
        ReceiverExamplesTests.awaitPort(receiver, receiverPort, output);
        return new Receiver(receiverPort, output);
    }

    private UUID delivery(Source source, Connection connection, String body) {
        Event event =
                data.event(
                        source,
                        "POST",
                        List.of(new Header("Content-Type", "application/json")),
                        body.getBytes(StandardCharsets.UTF_8));
        return data.delivery(event, connection).getId();
    }

    private DeliveryState stateOf(UUID id) {
        return deliveries.findById(id).orElseThrow().getState();
    }

    private String ackStatusOf(UUID id, int attemptNumber) {
        return attempts.findByNumber(id, attemptNumber)
                .map(DeliveryAttempt::getAckStatus)
                .orElse(null);
    }

    /** The acknowledgement of the first attempt, as the test says what went wrong. */
    private String ackOf(UUID id) {
        return attempts.findByNumber(id, 1)
                .map(attempt -> attempt.getAckStatus() + ": " + attempt.getAckMessage())
                .orElse("nothing");
    }

    private void makeDue(UUID id) {
        jdbc.sql("UPDATE deliveries SET state = 'RETRYING', next_attempt_at = now() WHERE id = ?")
                .param(id)
                .update();
    }

    private static void await(Receiver receiver, Supplier<Boolean> condition, Supplier<String> what)
            throws InterruptedException {
        Instant until = Instant.now().plus(IN_TIME);
        while (!condition.get() && Instant.now().isBefore(until)) {
            Thread.sleep(50);
        }
        assertThat(condition.get())
                .as(() -> what.get() + ". The receiver wrote: " + receiver.output())
                .isTrue();
    }
}
