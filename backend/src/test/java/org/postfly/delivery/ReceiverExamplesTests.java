package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.postfly.common.Header;
import org.postfly.destinations.Destination;

/**
 * The receivers of the skill for those who use Postfly ({@code skills/postfly/examples}), each run
 * as a program of its language and sent requests that Postfly's own code builds and signs ({@link
 * OutboundHeaders}, {@link DeliverySignature}). Each must take what Postfly signed, refuse what it
 * did not, and do the work of a delivery once.
 *
 * <p>A receiver whose language is not on this machine, or not in the version that the receiver
 * needs, is left out, but on CI ({@code CI}), which sets up every language: there it fails. The
 * Python of macOS is too old, for one.
 */
class ReceiverExamplesTests {

    static final Path EXAMPLES = Path.of("..", "skills", "postfly", "examples");

    private static final String SECRET = "whsec_example_7Hn2qLx9";

    static final Duration START = Duration.ofSeconds(60);

    /**
     * A JSON text that reading and writing it again would change: spaces, escapes, a name twice.
     */
    private static final byte[] JSON_AS_SENT =
            "{\"amount\": 1.0,  \"name\":\"Zo\\u00eb\",\n \"note\": \"café\", \"amount\": 2}"
                    .getBytes(StandardCharsets.UTF_8);

    /** A body that is no UTF-8. */
    private static final byte[] NOT_TEXT = {(byte) 0xff, (byte) 0xfe, 0x00, 0x7b};

    /** A row of the table of headers in the skill: the headers that it names, and the rest. */
    private static final Pattern HEADER_ROW =
            Pattern.compile("^\\| ([^|]+) \\|", Pattern.MULTILINE);

    private static final Pattern NAMED = Pattern.compile("`([A-Za-z-]+)`");

    enum Example {
        TYPESCRIPT(
                "receiver.mts",
                "node",
                "-e",
                "process.exit(Number(process.versions.node.split('.')[0]) >= 24 ? 0 : 1)"),
        PYTHON("receiver.py", "python3", "-c", "import sys; sys.exit(sys.version_info < (3, 10))"),
        JAVA("Receiver.java"),
        GO("receiver.go", "go", "version");

        final String file;

        /**
         * A command that succeeds when the language is on this machine, in the version that the
         * receiver needs. Java needs none: it is the one that runs these tests.
         */
        final List<String> check;

        Example(String file, String... check) {
            this.file = file;
            this.check = List.of(check);
        }
    }

    @ParameterizedTest
    @EnumSource(Example.class)
    void takesWhatPostflySignedRefusesTheRestAndHandlesADeliveryOnce(
            Example example, @TempDir Path temp) throws Exception {
        assumeTrue(
                runsHere(example) || System.getenv("CI") != null,
                "The language of " + example.file + " is not on this machine, or too old");
        assertThat(EXAMPLES.resolve(example.file)).exists();

        int port = freePort();
        ProcessBuilder builder = new ProcessBuilder(commandOf(example, temp));
        builder.directory(EXAMPLES.toFile());
        builder.environment().put("PORT", Integer.toString(port));
        builder.environment().put("POSTFLY_SIGNING_SECRET", SECRET);
        builder.redirectErrorStream(true);
        List<String> output = new CopyOnWriteArrayList<>();
        Process receiver = builder.start();
        Thread.ofVirtual().start(() -> collect(receiver, output));
        try {
            awaitPort(receiver, port, output);
            Receiving receiving = new Receiving(port);
            SoftAssertions softly = new SoftAssertions();
            Instant now = Instant.now();
            byte[] secret = SECRET.getBytes(StandardCharsets.UTF_8);
            byte[] json = "{\"type\":\"invoice.paid\"}".getBytes(StandardCharsets.UTF_8);
            UUID event = UUID.randomUUID();
            Delivery first = new Delivery(event, UUID.randomUUID());
            Delivery other = new Delivery(event, UUID.randomUUID());

            softly.assertThat(receiving.testRequest(secret, now))
                    .as("a test request")
                    .isEqualTo(200);
            softly.assertThat(receiving.send("POST", first.headers(1, secret, now, json), json))
                    .as("a delivery")
                    .isEqualTo(200);
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    first.headers(2, secret, now.plusSeconds(12), json),
                                    json))
                    .as("the same delivery again, at its second attempt")
                    .isEqualTo(200);
            softly.assertThat(receiving.send("POST", other.headers(1, secret, now, json), json))
                    .as("the same event through another connection")
                    .isEqualTo(200);

            Delivery put = new Delivery(UUID.randomUUID(), UUID.randomUUID());
            softly.assertThat(receiving.send("PUT", put.headers(1, secret, now, json), json))
                    .as("a delivery of a webhook that came with PUT")
                    .isEqualTo(200);
            Delivery asSent = new Delivery(UUID.randomUUID(), UUID.randomUUID());
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    asSent.headers(1, secret, now, JSON_AS_SENT),
                                    JSON_AS_SENT))
                    .as("a body that is checked as it came, before anything reads it")
                    .isEqualTo(200);
            Delivery notText = new Delivery(UUID.randomUUID(), UUID.randomUUID());
            softly.assertThat(
                            receiving.send(
                                    "POST", notText.headers(1, secret, now, NOT_TEXT), NOT_TEXT))
                    .as("a body that is no text")
                    .isEqualTo(200);
            Delivery empty = new Delivery(UUID.randomUUID(), UUID.randomUUID());
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    empty.headers(1, secret, now, new byte[0]),
                                    new byte[0]))
                    .as("an empty body")
                    .isEqualTo(200);

            Delivery refused = new Delivery(UUID.randomUUID(), UUID.randomUUID());
            byte[] changed = "{\"type\":\"invoice.paid!\"}".getBytes(StandardCharsets.UTF_8);
            softly.assertThat(
                            receiving.send("POST", refused.headers(1, secret, now, json), changed))
                    .as("a body that was changed after it was signed")
                    .isEqualTo(401);
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    refused.headers(
                                            1,
                                            "another secret".getBytes(StandardCharsets.UTF_8),
                                            now,
                                            json),
                                    json))
                    .as("a signature with another secret")
                    .isEqualTo(401);
            String signature = DeliverySignature.of(secret, now, json);
            String later = "t=" + (now.getEpochSecond() + 1) + signature.substring(12);
            softly.assertThat(receiving.send("POST", refused.signedAs(1, later, json), json))
                    .as("a signature whose time was changed")
                    .isEqualTo(401);
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    refused.headers(
                                            1, secret, now.minus(Duration.ofMinutes(10)), json),
                                    json))
                    .as("a signature of ten minutes ago")
                    .isEqualTo(401);
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    refused.headers(
                                            1, secret, now.plus(Duration.ofMinutes(10)), json),
                                    json))
                    .as("a signature of ten minutes ahead")
                    .isEqualTo(401);
            softly.assertThat(receiving.send("POST", refused.signedAs(1, null, json), json))
                    .as("a request without a signature")
                    .isEqualTo(401);
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    refused.signedAs(1, signature.substring(13), json),
                                    json))
                    .as("a signature without its time")
                    .isEqualTo(401);
            softly.assertThat(
                            receiving.send(
                                    "POST",
                                    refused.signedAs(1, "t=soon" + signature.substring(12), json),
                                    json))
                    .as("a signature whose time is no number")
                    .isEqualTo(401);
            softly.assertThat(receiving.send("POST", Delivery.withoutKey(signature), json))
                    .as("a signed delivery without its Idempotency-Key")
                    .isEqualTo(400);

            List<String> expected =
                    List.of(
                            first.handled(json),
                            other.handled(json),
                            put.handled(json),
                            asSent.handled(JSON_AS_SENT),
                            notText.handled(NOT_TEXT),
                            empty.handled(new byte[0]));
            softly.assertThat(awaitHandled(output, expected.size()))
                    .as("the work that was done, in the output of the receiver")
                    .isEqualTo(expected);
            softly.assertAll();
        } finally {
            receiver.descendants().forEach(ProcessHandle::destroy);
            receiver.destroy();
            receiver.waitFor();
        }
    }

    /** The skill says which headers Postfly sends, and how long a receiver may take. */
    @Test
    void skillNamesTheHeadersOfPostflyAndTheTimeout() throws IOException {
        Path skill = EXAMPLES.resolveSibling("SKILL.md");
        assumeTrue(Files.exists(skill), "skills/postfly is not next to the backend folder");
        String text = Files.readString(skill);
        int start = text.indexOf("\n## Writing a receiver\n");
        assertThat(start).as("the section of the receiver").isNotNegative();
        String section = text.substring(start, text.indexOf("\n## ", start + 1));
        List<String> named = new ArrayList<>();
        Matcher row = HEADER_ROW.matcher(section);
        while (row.find()) {
            Matcher name = NAMED.matcher(row.group(1));
            while (name.find()) {
                named.add(name.group(1));
            }
        }
        String prose = section.replaceAll("\\s+", " ");

        assertThat(named)
                .containsExactlyInAnyOrder(
                        OutboundHeaders.SIGNATURE,
                        OutboundHeaders.IDEMPOTENCY_KEY,
                        OutboundHeaders.EVENT_ID,
                        OutboundHeaders.DELIVERY_ID,
                        OutboundHeaders.ATTEMPT,
                        OutboundHeaders.TEST);
        assertThat(prose)
                .contains("`true` on a test request")
                .contains(
                        "the timeout of the destination: %d seconds,"
                                .formatted(
                                        new Destination("a", "http://127.0.0.1").getTimeoutMs()
                                                / 1000));
    }

    /** A delivery of an event through a connection, with its headers as Postfly sends them. */
    private record Delivery(UUID event, UUID connection, UUID id) {

        Delivery(UUID event, UUID connection) {
            this(event, connection, UUID.randomUUID());
        }

        String key() {
            return event + ":" + connection;
        }

        /** Signed at the moment, as {@code DeliverySender} signs every attempt when it sends it. */
        List<Header> headers(int attempt, byte[] secret, Instant at, byte[] body) {
            return signedAs(attempt, DeliverySignature.of(secret, at, body), body);
        }

        /** As {@code DeliverySender} builds them, with the signature given or none. */
        List<Header> signedAs(int attempt, String signature, byte[] body) {
            List<Header> ofPostfly = new ArrayList<>();
            ofPostfly.add(new Header(OutboundHeaders.EVENT_ID, event.toString()));
            ofPostfly.add(new Header(OutboundHeaders.DELIVERY_ID, id.toString()));
            ofPostfly.add(new Header(OutboundHeaders.ATTEMPT, Integer.toString(attempt)));
            ofPostfly.add(new Header(OutboundHeaders.IDEMPOTENCY_KEY, key()));
            if (signature != null) {
                ofPostfly.add(new Header(OutboundHeaders.SIGNATURE, signature));
            }
            return OutboundHeaders.build(
                    List.of(new Header("Content-Type", "application/json")), List.of(), ofPostfly);
        }

        static List<Header> withoutKey(String signature) {
            return List.of(
                    new Header("Content-Type", "application/json"),
                    new Header(OutboundHeaders.SIGNATURE, signature));
        }

        /** The line of the receiver's output that says it did the work of this delivery. */
        String handled(byte[] body) {
            return "handled " + key() + " (" + body.length + " bytes)";
        }
    }

    private record Receiving(int port) {

        int testRequest(byte[] secret, Instant at) throws IOException, InterruptedException {
            byte[] body = DeliverySender.TEST_BODY.getBytes(StandardCharsets.UTF_8);
            List<Header> headers =
                    List.of(
                            new Header("Content-Type", "application/json"),
                            new Header(OutboundHeaders.TEST, OutboundHeaders.TEST_VALUE),
                            new Header(
                                    OutboundHeaders.SIGNATURE,
                                    DeliverySignature.of(secret, at, body)));
            return send(DeliverySender.TEST_METHOD, headers, body);
        }

        /**
         * A client of the JDK for each request. The Python receivers answer as HTTP/1.0 and close
         * the connection after the answer, with no header that says so. A client that the requests
         * share keeps such a connection for the next request, which now and then goes out on it
         * after it closed and gets no answer: 16 of 20,000 requests in a row on a Mac, none with a
         * client each.
         */
        int send(String method, List<Header> headers, byte[] body)
                throws IOException, InterruptedException {
            HttpRequest.Builder request =
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/webhooks"))
                            .timeout(Duration.ofSeconds(10))
                            .method(method, HttpRequest.BodyPublishers.ofByteArray(body));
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

    private static List<String> commandOf(Example example, Path temp)
            throws IOException, InterruptedException {
        return switch (example) {
            case TYPESCRIPT -> List.of("node", example.file);
            case PYTHON -> List.of("python3", example.file);
            case JAVA ->
                    List.of(ProcessHandle.current().info().command().orElse("java"), example.file);
            case GO -> {
                // Built first and run by itself: go run would leave the receiver running when
                // it is stopped.
                Path binary = temp.resolve("receiver");
                Process build =
                        new ProcessBuilder("go", "build", "-o", binary.toString(), example.file)
                                .directory(EXAMPLES.toFile())
                                .inheritIO()
                                .start();
                assertThat(build.waitFor()).as("go build").isZero();
                yield List.of(binary.toString());
            }
        };
    }

    private static boolean runsHere(Example example) throws InterruptedException {
        return runsHere(example.check);
    }

    /** Whether the command succeeds, which an empty command does. */
    static boolean runsHere(List<String> command) throws InterruptedException {
        if (command.isEmpty()) {
            return true;
        }
        try {
            Process check =
                    new ProcessBuilder(command)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start();
            if (!check.waitFor(30, TimeUnit.SECONDS)) {
                check.destroyForcibly();
                return false;
            }
            return check.exitValue() == 0;
        } catch (IOException notThere) {
            return false;
        }
    }

    static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    static void awaitPort(Process receiver, int port, List<String> output)
            throws InterruptedException {
        Instant until = Instant.now().plus(START);
        while (Instant.now().isBefore(until)) {
            assertThat(receiver.isAlive()).as("the receiver runs: %s", output).isTrue();
            try (Socket ignored = new Socket("127.0.0.1", port)) {
                return;
            } catch (IOException notYet) {
                Thread.sleep(100);
            }
        }
        throw new AssertionError("The receiver did not listen in time: " + output);
    }

    private static List<String> awaitHandled(List<String> output, int count)
            throws InterruptedException {
        Instant until = Instant.now().plusSeconds(10);
        while (handledIn(output).size() < count && Instant.now().isBefore(until)) {
            Thread.sleep(50);
        }
        return handledIn(output);
    }

    private static List<String> handledIn(List<String> output) {
        return output.stream().filter(line -> line.startsWith("handled ")).toList();
    }

    static void collect(Process process, List<String> output) {
        try (BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                output.add(line);
            }
        } catch (IOException gone) {
            // The receiver was stopped.
        }
    }
}
