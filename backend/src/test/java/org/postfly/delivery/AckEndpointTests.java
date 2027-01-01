package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.within;
import static org.postfly.StubDestination.status;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postfly.IntegrationTest;
import org.postfly.LogLines;
import org.postfly.StubDestination;
import org.postfly.TestData;
import org.postfly.common.ApiException;
import org.postfly.connections.Connection;
import org.postfly.connections.ConnectionRepository;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationRepository;
import org.postfly.instance.PublicUrl;
import org.postfly.logging.LogContext;
import org.postfly.sources.Source;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The acknowledgements of the destinations that acknowledge later: {@code POST /ack/{id}}. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class AckEndpointTests {

    /** Where the acknowledgements of these tests come from, so that the limit counts them apart. */
    private static final String ADDRESS = "198.51.100.1";

    private static final String UNKNOWN_ID = "0193a6b2-7c1e-7000-8000-000000000001";

    private static final String SUCCEEDED = "{\"status\": \"succeeded\"}";

    /** A token as Postfly makes them, of no attempt. */
    private static final String OTHER_TOKEN = AckToken.create().value();

    @Autowired private MockMvcTester mvc;

    @Autowired private DeliveryRepository deliveries;

    @Autowired private DeliveryAttemptRepository attempts;

    @Autowired private DeliveryMetrics metrics;

    @Autowired private AckService ackService;

    @Autowired private MeterRegistry meters;

    @Autowired private DeliverySender sender;

    @Autowired private AttemptRecorder recorder;

    @Autowired private ConnectionRepository connections;

    @Autowired private DestinationRepository destinations;

    @Autowired private TransactionTemplate transaction;

    @Autowired private Clock clock;

    @Autowired private PublicUrl publicUrl;

    @Autowired private TestData data;

    @Autowired private JdbcClient jdbc;

    @Autowired private JsonMapper json;

    private final StubDestination stub = new StubDestination();
    private final ExecutorService background = Executors.newCachedThreadPool();

    private AttemptRunner runner;
    private Source source;
    private Connection connection;

    @BeforeEach
    void setUp() {
        runner =
                new AttemptRunner(
                        deliveries, sender, recorder, metrics, clock, publicUrl, () -> 0.5);
        source = data.source("orders");
        Destination destination = data.destination(stub.url("/agent"));
        destination.setAsyncAck(true);
        destinations.saveAndFlush(destination);
        connection = data.connection(source, destination);
    }

    @AfterEach
    void cleanUp() {
        background.shutdownNow();
        stub.close();
        data.deleteEverything();
    }

    // What an acknowledgement does

    @Test
    void acknowledgementThatTheWorkIsDoneDeliversTheDelivery() {
        Awaiting awaiting = awaiting();
        double before = acks("succeeded");

        MvcTestResult result =
                ack(awaiting, "{\"status\": \"succeeded\", \"message\": \"Reviewed the PR.\"}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(bodyOf(result))
                .isEqualTo(
                        json.readTree(
                                "{\"id\": \"%s\", \"state\": \"SUCCEEDED\"}"
                                        .formatted(awaiting.id())));
        Delivery after = find(awaiting);
        assertThat(after.getState()).isEqualTo(DeliveryState.SUCCEEDED);
        assertThat(after.getAckDeadline()).isNull();
        assertThat(after.getLastStatus()).as("of the answer that took it").isEqualTo(202);
        assertThat(after.getLastError()).isNull();
        assertThat(after.getAttemptCount()).isEqualTo(1);
        DeliveryAttempt attempt = attempt(awaiting);
        assertThat(attempt.getAckStatus()).isEqualTo("succeeded");
        assertThat(attempt.getAckMessage()).isEqualTo("Reviewed the PR.");
        assertThat(attempt.getAckedAt()).isCloseTo(Instant.now(), within(Duration.ofSeconds(5)));
        assertThat(acks("succeeded")).isEqualTo(before + 1);
    }

    @Test
    void acknowledgementThatTheWorkFailedFailsTheDelivery() {
        Awaiting awaiting = awaiting();
        double before = acks("failed");

        MvcTestResult result = ack(awaiting, "{\"status\": \"failed\", \"message\": \"No repo.\"}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(bodyOf(result).get("state").asString()).isEqualTo("FAILED");
        Delivery after = find(awaiting);
        assertThat(after.getState()).isEqualTo(DeliveryState.FAILED);
        assertThat(after.getLastError()).isEqualTo(AckService.FAILED_ERROR);
        assertThat(after.getNextAttemptAt()).isNull();
        assertThat(after.getAckDeadline()).isNull();
        assertThat(attempt(awaiting).getAckStatus()).isEqualTo("failed");
        assertThat(attempt(awaiting).getAckMessage()).isEqualTo("No repo.");
        assertThat(acks("failed")).isEqualTo(before + 1);
    }

    @Test
    void acknowledgementThatTheWorkFailedAndCanBeTriedAgainIsRetriedOnTheSchedule() {
        Awaiting awaiting = awaiting();

        MvcTestResult result = ack(awaiting, "{\"status\": \"failed\", \"retry\": true}");

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(bodyOf(result).get("state").asString()).isEqualTo("RETRYING");
        Delivery after = find(awaiting);
        assertThat(after.getState()).isEqualTo(DeliveryState.RETRYING);
        assertThat(after.getLastError()).isEqualTo(AckService.FAILED_ERROR);
        assertThat(after.getAckDeadline()).isNull();
        // The first wait of the default schedule is 10 seconds, moved by up to a fifth.
        assertThat(secondsToTheNextAttempt(awaiting)).isBetween(7.0, 12.0);
        assertThat(attempt(awaiting).getAckMessage()).isNull();
    }

    @Test
    void acknowledgementThatAsksForAnotherAttemptWhenNoneIsLeftFailsTheDelivery() {
        connection.setRetryPolicy(data.json("{\"maxAttempts\": 1}"));
        connections.saveAndFlush(connection);
        Awaiting awaiting = awaiting();

        MvcTestResult result = ack(awaiting, "{\"status\": \"failed\", \"retry\": true}");

        assertThat(bodyOf(result).get("state").asString()).isEqualTo("FAILED");
        assertThat(find(awaiting).getState()).isEqualTo(DeliveryState.FAILED);
    }

    @Test
    void anotherAttemptIsAskedForOnlyForWorkThatFailed() {
        Awaiting awaiting = awaiting();

        MvcTestResult result = ack(awaiting, "{\"status\": \"succeeded\", \"retry\": true}");

        assertThat(bodyOf(result).get("state").asString()).isEqualTo("SUCCEEDED");
    }

    @Test
    void retriedDeliveryIsAcknowledgedWithTheTokenOfItsNextAttempt() {
        Awaiting first = awaiting();
        ack(first, "{\"status\": \"failed\", \"retry\": true}");
        makeDue(first);
        stub.answer(status(202));
        runner.run(data.claim(first.id()));
        String second = stub.requests().getLast().header("Postfly-Ack-Token");

        assertThat(ack(first.id().toString(), "Bearer " + first.token(), SUCCEEDED, ADDRESS))
                .as("the token of the attempt before")
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(ack(first.id().toString(), "Bearer " + second, SUCCEEDED, ADDRESS))
                .hasStatus(HttpStatus.OK);

        assertThat(find(first).getState()).isEqualTo(DeliveryState.SUCCEEDED);
        assertThat(find(first).getAttemptCount()).isEqualTo(2);
        assertThat(attempts.findByNumber(first.id(), 1).orElseThrow().getAckStatus())
                .isEqualTo("failed");
        assertThat(attempts.findByNumber(first.id(), 2).orElseThrow().getAckStatus())
                .isEqualTo("succeeded");
    }

    // The same acknowledgement again, and another one

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"status\": \"succeeded\", \"message\": \"Done.\"}",
                "{\"status\": \"failed\", \"message\": \"Done.\"}",
                "{\"status\": \"failed\", \"retry\": true}"
            })
    void sameAcknowledgementAgainIsAnsweredAsTheFirstOneAndChangesNothing(String body) {
        Awaiting awaiting = awaiting();
        MvcTestResult first = ack(awaiting, body);
        Map<String, Object> row = data.deliveryRow(awaiting.id());
        Instant ackedAt = attempt(awaiting).getAckedAt();
        double counted = acks("succeeded") + acks("failed");

        MvcTestResult again = ack(awaiting, body);

        assertThat(again).hasStatus(HttpStatus.OK);
        assertThat(bodyOf(again)).isEqualTo(bodyOf(first));
        assertThat(data.deliveryRow(awaiting.id()))
                .usingRecursiveComparison()
                .ignoringFields("ack_token_hash")
                .isEqualTo(row);
        assertThat(attempt(awaiting).getAckedAt()).isEqualTo(ackedAt);
        assertThat(acks("succeeded") + acks("failed")).as("counted once").isEqualTo(counted);
    }

    static List<Arguments> otherAcknowledgements() {
        return List.of(
                Arguments.of(SUCCEEDED, "{\"status\": \"failed\"}", "SUCCEEDED"),
                Arguments.of(
                        SUCCEEDED,
                        "{\"status\": \"succeeded\", \"message\": \"Other.\"}",
                        "SUCCEEDED"),
                Arguments.of(
                        "{\"status\": \"failed\", \"message\": \"No.\"}",
                        "{\"status\": \"failed\"}",
                        "FAILED"),
                Arguments.of("{\"status\": \"failed\", \"retry\": true}", SUCCEEDED, "RETRYING"));
    }

    @ParameterizedTest
    @MethodSource("otherAcknowledgements")
    void otherAcknowledgementAfterTheFirstIsRefusedWithWhatTheDeliveryIs(
            String first, String other, String state) {
        Awaiting awaiting = awaiting();
        ack(awaiting, first);
        Map<String, Object> row = data.deliveryRow(awaiting.id());

        MvcTestResult result = ack(awaiting, other);

        assertRefused(result, HttpStatus.CONFLICT, "not_awaiting_ack");
        assertThat(bodyOf(result).at("/error/details"))
                .isEqualTo(json.readTree("{\"state\": \"%s\"}".formatted(state)));
        assertThat(data.deliveryRow(awaiting.id()))
                .usingRecursiveComparison()
                .ignoringFields("ack_token_hash")
                .isEqualTo(row);
    }

    @Test
    void acknowledgementOfADeliveryThatItsDestinationAnsweredAtOnceIsRefused() {
        stub.answer(status(200));
        Delivery delivery = data.delivery(data.event(source), connection);
        runner.run(data.claim(delivery.getId()));
        String token = stub.request().header("Postfly-Ack-Token");

        MvcTestResult result =
                ack(delivery.getId().toString(), "Bearer " + token, SUCCEEDED, ADDRESS);

        assertRefused(result, HttpStatus.CONFLICT, "not_awaiting_ack");
        assertThat(bodyOf(result).at("/error/details/state").asString()).isEqualTo("SUCCEEDED");
        assertThat(attempts.findByNumber(delivery.getId(), 1).orElseThrow().getAckStatus())
                .isNull();
    }

    // Who may acknowledge

    static List<Arguments> refusedTokens() {
        return List.of(
                Arguments.of("another token", "Bearer " + OTHER_TOKEN),
                Arguments.of("no header", null),
                Arguments.of("no Bearer", OTHER_TOKEN),
                Arguments.of("another scheme", "Basic " + OTHER_TOKEN),
                Arguments.of("a short token", "Bearer abc"),
                Arguments.of("an API key", "Bearer pf_" + "a".repeat(40)),
                Arguments.of("a token with more", "Bearer " + OTHER_TOKEN + " more"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedTokens")
    void acknowledgementWithoutTheTokenOfTheAttemptIsRefused(
            String what, @Nullable String authorization) {
        Awaiting awaiting = awaiting();
        Map<String, Object> row = data.deliveryRow(awaiting.id());

        MvcTestResult result = ack(awaiting.id().toString(), authorization, SUCCEEDED, ADDRESS);

        assertUnknown(result);
        assertThat(data.deliveryRow(awaiting.id()))
                .usingRecursiveComparison()
                .ignoringFields("ack_token_hash")
                .isEqualTo(row);
        assertThat(attempt(awaiting).getAckStatus()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {UNKNOWN_ID, "not-an-id", "1"})
    void acknowledgementOfADeliveryThatThereIsNotIsRefusedAsAWrongTokenIs(String id) {
        Awaiting awaiting = awaiting();

        assertUnknown(ack(id, "Bearer " + awaiting.token(), SUCCEEDED, ADDRESS));
    }

    @Test
    void tokenOfOneDeliveryAcknowledgesNoOther() {
        Awaiting one = awaiting();
        Awaiting other = awaiting();

        assertUnknown(ack(other.id().toString(), "Bearer " + one.token(), SUCCEEDED, ADDRESS));

        assertThat(find(other).getState()).isEqualTo(DeliveryState.AWAITING_ACK);
    }

    @Test
    void schemeOfTheHeaderCanBeInAnyCase() {
        Awaiting awaiting = awaiting();

        assertThat(ack(awaiting.id().toString(), "bearer " + awaiting.token(), SUCCEEDED, ADDRESS))
                .hasStatus(HttpStatus.OK);
    }

    @Test
    void bodyIsReadOnlyForTheTokenOfTheAttempt() {
        Awaiting awaiting = awaiting();

        assertUnknown(
                ack(awaiting.id().toString(), "Bearer " + OTHER_TOKEN, "{\"x\": 1}", ADDRESS));
    }

    // What the body says

    static List<Arguments> bodiesThatCannotBeUsed() {
        return List.of(
                Arguments.of("{}", "status"),
                Arguments.of("{\"status\": null}", "status"),
                Arguments.of("{\"status\": \"done\"}", "status"),
                Arguments.of("{\"status\": \"SUCCEEDED\"}", "status"),
                Arguments.of("{\"status\": \"expired\"}", "status"),
                Arguments.of("{\"status\": 1}", "status"),
                Arguments.of("{\"status\": \"failed\", \"retry\": \"true\"}", "retry"),
                Arguments.of("{\"status\": \"failed\", \"message\": 5}", "message"),
                Arguments.of(
                        "{\"status\": \"failed\", \"message\": \"%s\"}".formatted("m".repeat(501)),
                        "message"),
                Arguments.of("{\"status\": \"failed\", \"message\": \"a\\u0000b\"}", "message"),
                Arguments.of("{\"status\": \"succeeded\", \"state\": \"done\"}", "state"));
    }

    @ParameterizedTest
    @MethodSource("bodiesThatCannotBeUsed")
    void bodyThatCannotBeUsedIsRefusedAtItsField(String body, String field) {
        Awaiting awaiting = awaiting();

        MvcTestResult result = ack(awaiting, body);

        assertRefused(result, HttpStatus.BAD_REQUEST, "invalid_input");
        assertThat(bodyOf(result).at("/error/details/field").asString()).isEqualTo(field);
        assertThat(find(awaiting).getState()).isEqualTo(DeliveryState.AWAITING_ACK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[]", "\"succeeded\"", "null", "{not json"})
    void bodyThatIsNoJsonObjectIsRefused(String body) {
        Awaiting awaiting = awaiting();

        assertRefused(ack(awaiting, body), HttpStatus.BAD_REQUEST, "invalid_body");
        assertThat(find(awaiting).getState()).isEqualTo(DeliveryState.AWAITING_ACK);
    }

    @Test
    void bodyThatIsNotSentAsJsonIsRefused() {
        Awaiting awaiting = awaiting();

        MvcTestResult result =
                mvc.post()
                        .uri("/ack/" + awaiting.id())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + awaiting.token())
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{\"status\": \"succeeded\"}")
                        .exchange();

        assertRefused(result, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type");
        assertThat(find(awaiting).getState()).isEqualTo(DeliveryState.AWAITING_ACK);
    }

    @Test
    void bodyOfMoreThanAMebibyteIsRefused() {
        Awaiting awaiting = awaiting();
        String message = "m".repeat(1024 * 1024);

        MvcTestResult result =
                ack(awaiting, "{\"status\": \"failed\", \"message\": \"%s\"}".formatted(message));

        assertRefused(result, HttpStatus.CONTENT_TOO_LARGE, "body_too_large");
        assertThat(find(awaiting).getState()).isEqualTo(DeliveryState.AWAITING_ACK);
    }

    @Test
    void messageOfFiveHundredCharactersIsTaken() {
        Awaiting awaiting = awaiting();
        String message = "é".repeat(500);

        assertThat(
                        ack(
                                awaiting,
                                "{\"status\": \"failed\", \"message\": \"%s\"}".formatted(message)))
                .hasStatus(HttpStatus.OK);

        assertThat(attempt(awaiting).getAckMessage()).isEqualTo(message);
    }

    // When the time for the acknowledgement is up

    @Test
    void waitWhoseTimeIsUpIsTriedAgainOnTheSchedule() {
        Awaiting late = awaiting();
        Awaiting onTime = awaiting();
        overdue(late);
        double before = acks("expired");

        assertThat(ackService.endLateWaits()).isOne();

        Delivery after = find(late);
        assertThat(after.getState()).isEqualTo(DeliveryState.RETRYING);
        assertThat(after.getLastError()).isEqualTo(AckService.LATE_ERROR);
        assertThat(after.getLastStatus()).as("of the answer that took it").isEqualTo(202);
        assertThat(after.getAckDeadline()).isNull();
        assertThat(secondsToTheNextAttempt(late)).isBetween(7.0, 12.0);
        DeliveryAttempt attempt = attempt(late);
        assertThat(attempt.getAckStatus()).isEqualTo("expired");
        assertThat(attempt.getAckMessage()).isNull();
        assertThat(attempt.getAckedAt()).isCloseTo(Instant.now(), within(Duration.ofSeconds(5)));
        assertThat(acks("expired")).isEqualTo(before + 1);
        assertThat(find(onTime).getState()).isEqualTo(DeliveryState.AWAITING_ACK);
        assertThat(ackService.endLateWaits()).as("once").isZero();
    }

    @Test
    void waitWhoseTimeIsUpAfterTheLastAttemptFails() {
        connection.setRetryPolicy(data.json("{\"maxAttempts\": 1}"));
        connections.saveAndFlush(connection);
        Awaiting late = awaiting();
        overdue(late);

        assertThat(ackService.endLateWaits()).isOne();

        Delivery after = find(late);
        assertThat(after.getState()).isEqualTo(DeliveryState.FAILED);
        assertThat(after.getLastError()).isEqualTo(AckService.LATE_ERROR);
        assertThat(after.getNextAttemptAt()).isNull();
        assertThat(attempt(late).getAckStatus()).isEqualTo("expired");
    }

    @Test
    void moreLateWaitsThanALookTakesAtATimeAreEndedAtOneLook() {
        List<Awaiting> late = new ArrayList<>();
        for (int i = 0; i < AckService.LATE_AT_A_TIME + 5; i++) {
            late.add(awaiting());
        }
        late.forEach(this::overdue);

        assertThat(ackService.endLateWaits()).isEqualTo(late.size());

        assertThat(late)
                .allSatisfy(awaiting ->
                        assertThat(find(awaiting).getState()).isEqualTo(DeliveryState.RETRYING));
    }

    @Test
    void acknowledgementAfterTheTimeIsRefusedAsTheEndOfTheTimeLeftTheDelivery() {
        Awaiting late = awaiting();
        overdue(late);
        double succeeded = acks("succeeded");
        double expired = acks("expired");

        MvcTestResult result = ack(late, SUCCEEDED);

        assertRefused(result, HttpStatus.CONFLICT, "not_awaiting_ack");
        assertThat(bodyOf(result).at("/error/details/state").asString()).isEqualTo("RETRYING");
        assertThat(find(late).getLastError()).isEqualTo(AckService.LATE_ERROR);
        assertThat(attempt(late).getAckStatus()).isEqualTo("expired");
        assertThat(acks("succeeded")).isEqualTo(succeeded);
        assertThat(acks("expired")).isEqualTo(expired + 1);
        assertRefused(ack(late, SUCCEEDED), HttpStatus.CONFLICT, "not_awaiting_ack");
        assertThat(acks("expired")).as("once").isEqualTo(expired + 1);
    }

    // An acknowledgement before the answer 202 is stored

    @Test
    void acknowledgementThatComesBeforeTheAnswerIsStoredWaitsForIt() throws Exception {
        CountDownLatch answer = new CountDownLatch(1);
        stub.answer(out -> {
            answer.await(StubDestination.LONG.toSeconds(), TimeUnit.SECONDS);
            status(202).write(out);
        });
        Delivery delivery = data.delivery(data.event(source), connection);
        Delivery claimed = data.claim(delivery.getId());
        Future<?> attempt = background.submit(() -> runner.run(claimed));
        String token = tokenOfTheRequest();
        Future<MvcTestResult> acked =
                background.submit(() ->
                        ack(delivery.getId().toString(), "Bearer " + token, SUCCEEDED, ADDRESS));

        Thread.sleep(500);
        assertThat(acked).as("it waits").isNotDone();
        answer.countDown();

        attempt.get(10, TimeUnit.SECONDS);
        MvcTestResult result = acked.get(10, TimeUnit.SECONDS);
        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(bodyOf(result).get("state").asString()).isEqualTo("SUCCEEDED");
        assertThat(deliveries.findById(delivery.getId()).orElseThrow().getState())
                .isEqualTo(DeliveryState.SUCCEEDED);
    }

    @Test
    void acknowledgementOfADeliveryThatStaysInFlightIsRefusedAfterAWhile() {
        Delivery delivery = data.delivery(data.event(source), connection);
        data.claim(delivery.getId());
        AckToken token = AckToken.create();
        deliveries.holdAckToken(delivery.getId(), 1, token.hash());
        AckService briefly =
                new AckService(
                        deliveries,
                        attempts,
                        metrics,
                        transaction,
                        clock,
                        Duration.ofMillis(600),
                        () -> 0.5);
        long started = System.nanoTime();

        assertThat(
                        catchThrowableOfType(
                                ApiException.class,
                                () ->
                                        briefly.ack(
                                                delivery.getId().toString(),
                                                "Bearer " + token.value(),
                                                json.readTree(SUCCEEDED))))
                .satisfies(refused -> {
                    assertThat(refused.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(refused.code()).isEqualTo("not_awaiting_ack");
                    assertThat(refused.details()).isEqualTo(Map.of("state", "IN_FLIGHT"));
                });
        assertThat(Duration.ofNanos(System.nanoTime() - started))
                .isGreaterThanOrEqualTo(Duration.ofMillis(600));
        assertThat(deliveries.findById(delivery.getId()).orElseThrow().getState())
                .isEqualTo(DeliveryState.IN_FLIGHT);
    }

    // The limit of an address

    @Test
    void addressThatSendsTooManyIsRefusedForAWhile() {
        String busy = "198.51.100.200";
        // The bucket fills up again while they are sent, by 10 a second.
        int letIn = 0;
        MvcTestResult refused = ack(UNKNOWN_ID, null, SUCCEEDED, busy);
        while (letIn < 2 * AckLimit.A_MINUTE && refused.getResponse().getStatus() == 401) {
            letIn++;
            refused = ack(UNKNOWN_ID, null, SUCCEEDED, busy);
        }

        assertThat(letIn).isBetween(AckLimit.A_MINUTE, AckLimit.A_MINUTE + 100);
        assertRefused(refused, HttpStatus.TOO_MANY_REQUESTS, "rate_limited");
        long seconds = bodyOf(refused).at("/error/details/retryAfterSeconds").longValue();
        assertThat(seconds).isBetween(1L, 60L);
        assertThat(refused.getResponse().getHeader(HttpHeaders.RETRY_AFTER))
                .isEqualTo(String.valueOf(seconds));
        assertThat(ack(UNKNOWN_ID, null, SUCCEEDED, "198.51.100.201"))
                .as("another address")
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // What is kept and said about it

    @Test
    void tokenAndMessageAreNotInTheLogAndTheLineHasTheDelivery(CapturedOutput output) {
        Awaiting awaiting = awaiting();
        MDC.clear();

        try (LogLines lines = LogLines.open()) {
            ack(awaiting, "{\"status\": \"succeeded\", \"message\": \"secret-of-the-agent\"}");

            assertThat(lines.contextOf("was acknowledged as succeeded"))
                    .containsEntry(LogContext.DELIVERY_ID, awaiting.id().toString());
        } finally {
            MDC.clear();
        }
        assertThat(output.getAll())
                .doesNotContain(awaiting.token())
                .doesNotContain("secret-of-the-agent");
    }

    @Test
    void acknowledgementsAreCountedFromTheStart() {
        for (String result : List.of("succeeded", "failed", "expired")) {
            assertThat(meters.find("postfly.acks").tag("result", result).counter())
                    .as(result)
                    .isNotNull();
        }
    }

    /** A delivery that its destination took with 202, and the token of its attempt. */
    private record Awaiting(UUID id, String token) {}

    private Awaiting awaiting() {
        stub.answer(status(202));
        Delivery delivery = data.delivery(data.event(source), connection);
        runner.run(data.claim(delivery.getId()));
        String token = stub.requests().getLast().header("Postfly-Ack-Token");
        assertThat(deliveries.findById(delivery.getId()).orElseThrow().getState())
                .isEqualTo(DeliveryState.AWAITING_ACK);
        return new Awaiting(delivery.getId(), token);
    }

    private String tokenOfTheRequest() throws InterruptedException {
        long until = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (stub.requests().isEmpty() && System.nanoTime() < until) {
            Thread.sleep(20);
        }
        return stub.request().header("Postfly-Ack-Token");
    }

    private MvcTestResult ack(Awaiting awaiting, String body) {
        return ack(awaiting.id().toString(), "Bearer " + awaiting.token(), body, ADDRESS);
    }

    private MvcTestResult ack(
            String id, @Nullable String authorization, @Nullable String body, String address) {
        var request =
                mvc.post()
                        .uri("/ack/" + id)
                        .with(sent -> {
                            sent.setRemoteAddr(address);
                            return sent;
                        });
        if (authorization != null) {
            request = request.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        if (body != null) {
            request = request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return request.exchange();
    }

    private void assertUnknown(MvcTestResult result) {
        assertRefused(result, HttpStatus.UNAUTHORIZED, "unauthenticated");
        assertThat(bodyOf(result).at("/error/message").asString())
                .isEqualTo(AckService.TOKEN_MESSAGE);
        assertThat(result.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE))
                .isEqualTo("Bearer");
    }

    private void assertRefused(MvcTestResult result, HttpStatus status, String code) {
        assertThat(result).hasStatus(status);
        assertThat(bodyOf(result).at("/error/code").asString()).isEqualTo(code);
        Set<String> inTheGuide = DeliveryDocumentationTests.errorsOfAnAcknowledgement();
        if (!inTheGuide.isEmpty()) {
            assertThat(inTheGuide)
                    .as("the errors of an acknowledgement in docs/deliveries.md")
                    .contains(status.value() + " " + code);
        }
    }

    private JsonNode bodyOf(MvcTestResult result) {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    private Delivery find(Awaiting awaiting) {
        return deliveries.findById(awaiting.id()).orElseThrow();
    }

    private DeliveryAttempt attempt(Awaiting awaiting) {
        return attempts.findByNumber(awaiting.id(), find(awaiting).getAttemptCount()).orElseThrow();
    }

    private double acks(String result) {
        return meters.get("postfly.acks").tag("result", result).counter().count();
    }

    private void makeDue(Awaiting awaiting) {
        jdbc.sql("UPDATE deliveries SET next_attempt_at = now() WHERE id = ?")
                .param(awaiting.id())
                .update();
    }

    /** Moves the end of the time to acknowledge the delivery a second into the past. */
    private void overdue(Awaiting awaiting) {
        jdbc.sql("UPDATE deliveries SET ack_deadline = now() - interval '1 second' WHERE id = ?")
                .param(awaiting.id())
                .update();
    }

    private double secondsToTheNextAttempt(Awaiting awaiting) {
        return jdbc.sql(
                        "SELECT extract(epoch FROM next_attempt_at - now())::float8 FROM deliveries"
                                + " WHERE id = ?")
                .param(awaiting.id())
                .query(Double.class)
                .single();
    }
}
