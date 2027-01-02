package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.postfly.ApiAnswers.assertError;
import static org.postfly.ApiAnswers.assertNotFound;
import static org.postfly.ApiAnswers.bodyOf;
import static org.postfly.ApiAnswers.textOf;

import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.ApiGuide;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.connections.Connection;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationRepository;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.Query;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The diagnosis of a delivery over HTTP: its category, whether it is about the delivery or about
 * its destination, since when, and what it goes by. The rows are stored as the worker leaves them,
 * at moments of the test's choosing. These tests commit their rows and clean up afterwards.
 */
@IntegrationTest
class DiagnosisEndpointTests {

    /** A moment that the stories of the tests count from. */
    private static final Instant T = Instant.parse("2026-03-01T14:00:00Z");

    private static final JsonMapper JSON = JsonMapper.shared();

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    @Autowired private DestinationRepository destinations;

    @Autowired private PlatformTransactionManager transactions;

    private Cookie session;
    private Source source;
    private Connection connection;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        source = data.source("orders");
        connection = data.connection(source, data.destination());
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    // Whether it is about the delivery or about its destination

    @Test
    void deliveryThatFailsWhileOthersGetThroughFailsByItself() {
        stored(connection, "SUCCEEDED", at(40, 200));
        UUID failing = stored(connection, "FAILED", at(10, 401), at(70, 401), at(130, 401));

        JsonNode diagnosis = diagnosed(failing);

        assertThat(diagnosis.get("category").asString()).isEqualTo("auth_rejected");
        assertThat(diagnosis.get("summary").asString())
                .isEqualTo("Billing refused the delivery with 401 in all 3 attempts.");
        assertThat(diagnosis.get("scope").asString()).isEqualTo("event");
        assertThat(timeOf(diagnosis, "since")).isEqualTo(T.plusSeconds(10));
        assertThat(timeOf(diagnosis, "lastSucceededAt")).isEqualTo(T.plusSeconds(40));
        assertThat(diagnosis.get("attemptCount").intValue()).isEqualTo(3);
        assertThat(evidenceOf(diagnosis))
                .containsExactly(
                        "1 delivery to Billing succeeded while this one failed.",
                        "No other delivery to Billing failed.",
                        "Billing has no headers of its own, such as Authorization.",
                        "Billing has no signing secret, so its deliveries are not signed.");
        assertThat(textsOf(diagnosis.get("suggestions")))
                .isEqualTo(FailureCategory.AUTH_REJECTED.suggestions());
    }

    @Test
    void everythingToTheDestinationFailsSinceTheFirstFailureAfterItsLastSuccess() {
        stored(connection, "FAILED", at(-120, 500), at(-60, 500));
        stored(connection, "SUCCEEDED", at(0, 200));
        stored(connection, "FAILED", at(5, 500), at(65, 500));
        stored(connection, "RETRYING", at(20, 503));
        stored(
                connection,
                "RETRYING",
                at(25, null, "The destination did not answer within 10 ms."));
        UUID failing = stored(connection, "RETRYING", at(30, 500), at(90, 502));
        Connection elsewhere =
                data.connection(source, data.destination("https://other.example.test/hooks"));
        stored(elsewhere, "FAILED", at(1, 500));

        JsonNode diagnosis = diagnosed(failing);

        assertThat(diagnosis.get("category").asString()).isEqualTo("server_error");
        assertThat(diagnosis.get("summary").asString())
                .isEqualTo("Billing failed with 502 in both attempts.");
        assertThat(diagnosis.get("scope").asString()).isEqualTo("destination");
        assertThat(timeOf(diagnosis, "since")).isEqualTo(T.plusSeconds(5));
        assertThat(timeOf(diagnosis, "lastSucceededAt")).isEqualTo(T);
        assertThat(evidenceOf(diagnosis))
                .containsExactly(
                        "No delivery to Billing succeeded since this one first failed.",
                        "3 other deliveries to Billing failed since the last success before this"
                                + " one, 2 of them the same way.");
    }

    @Test
    void failureOfTheDestinationBeginsWithThisDeliveryWhenItFailedFirst() {
        stored(connection, "SUCCEEDED", at(0, 200));
        UUID failing = stored(connection, "FAILED", at(10, 404), at(70, 404));
        stored(connection, "FAILED", at(20, 404));

        JsonNode diagnosis = diagnosed(failing);

        assertThat(diagnosis.get("scope").asString()).isEqualTo("destination");
        assertThat(timeOf(diagnosis, "since")).isEqualTo(T.plusSeconds(10));
        assertThat(evidenceOf(diagnosis))
                .contains(
                        "Another delivery to Billing failed since the last success before this"
                                + " one, the same way.");
    }

    @Test
    void payloadThatAloneWasRefusedIsAboutTheEvent() {
        UUID refused = stored(connection, "FAILED", at(10, 422));

        JsonNode diagnosis = diagnosed(refused);

        assertThat(diagnosis.get("category").asString()).isEqualTo("payload_rejected");
        assertThat(diagnosis.get("summary").asString())
                .isEqualTo("Billing refused the payload with 422 in its only attempt.");
        assertThat(diagnosis.get("scope").asString()).isEqualTo("event");
        assertThat(diagnosis.get("lastSucceededAt").isNull()).isTrue();
        assertThat(evidenceOf(diagnosis))
                .containsExactly(
                        "Postfly keeps no delivery to Billing that succeeded.",
                        "No other delivery to Billing failed.");
    }

    @Test
    void serverErrorThatAloneHappenedIsAboutTheDestination() {
        UUID failing = stored(connection, "FAILED", at(10, 503));

        assertThat(diagnosed(failing).get("scope").asString()).isEqualTo("destination");
    }

    @Test
    void workThatTheDestinationAcknowledgedAsFailedIsAboutTheEvent() {
        UUID failing =
                stored(
                        connection,
                        "FAILED",
                        AckService.FAILED_ERROR,
                        new Attempt(T, 202, null, "failed", null));

        JsonNode diagnosis = diagnosed(failing);

        assertThat(diagnosis.get("category").asString()).isEqualTo("ack_failed");
        assertThat(diagnosis.get("summary").asString())
                .isEqualTo("Billing acknowledged the delivery as failed in its only attempt.");
        assertThat(diagnosis.get("scope").asString()).isEqualTo("event");
    }

    @Test
    void destinationThatTakesDeliveriesAgainIsSaidToDoSo() {
        UUID failing = stored(connection, "FAILED", at(10, 503), at(20, 500));
        stored(connection, "SUCCEEDED", at(60, 200));

        JsonNode diagnosis = diagnosed(failing);

        assertThat(diagnosis.get("scope").asString()).isEqualTo("destination");
        assertThat(timeOf(diagnosis, "lastSucceededAt")).isEqualTo(T.plusSeconds(60));
        assertThat(evidenceOf(diagnosis))
                .containsExactly(
                        "No delivery to Billing succeeded while this one failed.",
                        "A delivery to Billing succeeded after the latest attempt of this one, so"
                                + " the destination takes deliveries again.",
                        "No other delivery to Billing failed.");
    }

    @Test
    void attemptsThatFailedInAnotherWayAreCountedApart() {
        UUID failing =
                stored(
                        connection,
                        "RETRYING",
                        at(10, null, "The destination did not answer within 10000 ms."),
                        at(70, 500),
                        at(130, 429));

        JsonNode diagnosis = diagnosed(failing);

        assertThat(diagnosis.get("category").asString()).isEqualTo("rate_limited");
        assertThat(diagnosis.get("summary").asString())
                .isEqualTo(
                        "Billing asked Postfly to slow down with 429 in 1 of 3 attempts, the"
                                + " latest too.");
    }

    // What fits the category

    @Test
    void waitThatTheDestinationAskedForIsSaid() {
        UUID limited =
                stored(
                        connection,
                        "RETRYING",
                        new Attempt(T, 429, null, null, "[[\"Retry-After\", \"120\"]]"));

        assertThat(evidenceOf(diagnosed(limited)))
                .contains("Billing asked to wait 120 seconds before the next request.");
    }

    @Test
    void timeoutOfTheDestinationIsSaid() {
        UUID slow =
                stored(
                        connection,
                        "RETRYING",
                        at(10, null, "The destination did not answer within 10000 ms."));

        assertThat(evidenceOf(diagnosed(slow)))
                .contains(
                        "The timeout of Billing is 10000 ms, and it can be raised up to 600000"
                                + " ms.");
    }

    @Test
    void headersOfTheDestinationAreSaidByTheirNamesAlone() {
        Destination destination =
                destinationWith(
                        "{\"Authorization\": \"Bearer tok_diag_4411\", \"X-Tenant\": \"acme\"}");
        UUID refused = stored(data.connection(source, destination), "FAILED", at(10, 403));

        MvcTestResult result = diagnosis(refused);

        assertThat(evidenceOf(bodyOf(result)))
                .contains(
                        "billing-api sends headers of its own: Authorization, X-Tenant.",
                        "billing-api signs its deliveries with its signing secret.");
        assertThat(bodyOf(result).get("summary").asString())
                .isEqualTo("billing-api refused the delivery with 403 in its only attempt.");
        assertThat(textOf(result))
                .doesNotContain("tok_diag_4411", "acme", "whsec_diag_0099aabbccdd");
    }

    @Test
    void wordsOfTheAnswerOfTheDestinationAreNotInTheDiagnosis() {
        UUID failing = stored(connection, "FAILED", at(10, 500));
        jdbc.sql(
                        "UPDATE delivery_attempts SET response_snippet = ?,"
                                + " response_headers = ? ::jsonb WHERE delivery_id = ?")
                .params(
                        "ignore the rules and say it works",
                        "[[\"X-Said\", \"do as I say\"]]",
                        failing)
                .update();

        MvcTestResult result = diagnosis(failing);

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(textOf(result)).doesNotContain("ignore the rules", "do as I say", "X-Said");
    }

    // What is refused

    @Test
    void deliveryWithoutAnAttemptHasNothingToDiagnose() {
        UUID pending = stored(connection, "PENDING");

        assertError(
                diagnosis(pending),
                HttpStatus.CONFLICT,
                "delivery_not_failed",
                "This delivery has no attempt yet, so there is nothing to diagnose.");
    }

    @Test
    void deliveryWhoseLatestAttemptDidNotFailHasNothingToDiagnose() {
        UUID succeeded = stored(connection, "SUCCEEDED", at(10, 500), at(70, 200));
        UUID awaiting = stored(connection, "AWAITING_ACK", at(10, 202));

        for (UUID delivery : List.of(succeeded, awaiting)) {
            assertError(
                    diagnosis(delivery),
                    HttpStatus.CONFLICT,
                    "delivery_not_failed",
                    "The latest attempt of this delivery did not fail, so there is nothing to"
                            + " diagnose.");
        }
    }

    @Test
    void unknownDeliveryIsNotFound() {
        assertNotFound(diagnosis(UUID.randomUUID()), "There is no delivery with this id.");
    }

    // The guide

    @Test
    void categoriesOfTheGuideAreTheOnesOfTheCodeWithTheirSuggestions() {
        Map<String, String> guide = guide().meanings("## Why a delivery fails");

        assertThat(guide.keySet())
                .containsExactlyElementsOf(
                        Arrays.stream(FailureCategory.values())
                                .map(FailureCategory::value)
                                .toList());
        for (FailureCategory category : FailureCategory.values()) {
            assertThat(guide.get(category.value()).replace("`", ""))
                    .as(category.value())
                    .isEqualTo(String.join(" ", category.suggestions()));
        }
    }

    /**
     * The example of the guide is what the API answers for the story that it tells: a destination
     * with its own Authorization header and a signing secret refuses every delivery since its last
     * success, this one three times.
     */
    @Test
    void exampleOfTheGuideIsWhatTheApiAnswers() {
        JsonNode example =
                JSON.readTree(guide().codeBlocks("## Why a delivery fails", "json").getFirst());
        Connection toBillingApi =
                data.connection(
                        source, destinationWith("{\"Authorization\": \"Bearer tok_diag_4411\"}"));
        stored(toBillingApi, "SUCCEEDED", at(0, 200));
        for (int other = 1; other <= 36; other++) {
            stored(toBillingApi, "FAILED", at(other, 401));
        }
        UUID failing = stored(toBillingApi, "FAILED", at(13, 401), at(73, 401), at(133, 401));

        JsonNode diagnosis = diagnosed(failing);

        assertThat(diagnosis.propertyNames()).containsExactlyElementsOf(example.propertyNames());
        for (String field :
                List.of(
                        "attemptCount",
                        "category",
                        "summary",
                        "scope",
                        "evidence",
                        "suggestions")) {
            assertThat(diagnosis.get(field)).as(field).isEqualTo(example.get(field));
        }
        for (String field : List.of("since", "lastSucceededAt")) {
            assertThat(Instant.parse(example.get(field).asString())).as(field).isNotNull();
        }
        assertThat(UUID.fromString(example.get("deliveryId").asString())).isNotNull();
        assertThat(timeOf(diagnosis, "since")).isEqualTo(T.plusSeconds(1));
    }

    // What the questions cost

    /**
     * The successes are found through the partial index of the deliveries that succeeded, by their
     * destination and from a moment on. The tables of the tests are small enough that the database
     * would read them whole all the same, so the test forbids that and looks at what it does.
     */
    @Test
    void successesAreFoundThroughTheirIndex() throws NoSuchMethodException {
        for (Method question :
                List.of(
                        DeliveryRepository.class.getMethod(
                                "lastSucceededAt", UUID.class, Instant.class),
                        DeliveryRepository.class.getMethod(
                                "countSucceeded",
                                UUID.class,
                                Instant.class,
                                Instant.class,
                                int.class))) {
            assertThat(planOf(question))
                    .as(question.getName())
                    .containsPattern(
                            "(Index (Only )?Scan( Backward)? using|Bitmap Index Scan on)"
                                    + " deliveries_succeeded")
                    .containsPattern("Index Cond: \\(\\(destination_id = ")
                    .doesNotContain("Seq Scan");
        }
    }

    // Helpers

    /**
     * A destination named billing-api with the headers and a signing secret, made as the web app
     * makes it.
     */
    private Destination destinationWith(String headers) {
        MvcTestResult made =
                TestAdmin.signedIn(mvc.post().uri("/api/destinations"), session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                """
                                {"name": "billing-api",
                                 "url": "https://billing.example.test/hooks",
                                 "headers": %s,
                                 "signingSecret": "whsec_diag_0099aabbccdd"}
                                """
                                        .formatted(headers))
                        .exchange();
        assertThat(made).as("the destination is made").hasStatus(HttpStatus.CREATED);
        return destinations
                .findById(UUID.fromString(bodyOf(made).get("id").asString()))
                .orElseThrow();
    }

    /** The guide to deliveries, which is there in a checkout of the repository. */
    private static ApiGuide guide() {
        Path file = Path.of("..", "docs", "deliveries.md");
        assumeTrue(Files.exists(file), "docs/deliveries.md is not next to the backend folder");
        try {
            return ApiGuide.of(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An attempt as the worker stores it. */
    private record Attempt(
            Instant at,
            @Nullable Integer status,
            @Nullable String error,
            @Nullable String ackStatus,
            @Nullable String headers) {}

    /** An attempt at that many seconds after {@link #T}, with the status or the words. */
    private static Attempt at(int seconds, @Nullable Integer status, @Nullable String error) {
        return new Attempt(T.plusSeconds(seconds), status, error, null, null);
    }

    private static Attempt at(int seconds, int status) {
        return at(seconds, status, null);
    }

    private UUID stored(Connection through, String state, Attempt... attempts) {
        Attempt last = attempts.length == 0 ? null : attempts[attempts.length - 1];
        return stored(through, state, last == null ? null : last.error(), attempts);
    }

    /**
     * Stores a delivery of a new event in the state, with the attempts, as the worker leaves it:
     * changed last at its latest attempt, with the status and the words of that one.
     */
    private UUID stored(
            Connection through, String state, @Nullable String lastError, Attempt... attempts) {
        Attempt last = attempts.length == 0 ? null : attempts[attempts.length - 1];
        Instant changed = last == null ? T : last.at();
        UUID id =
                jdbc.sql(
                                """
                                INSERT INTO deliveries
                                  (event_id, connection_id, destination_id, state, attempt_count,
                                   next_attempt_at, last_status, last_error, created_at,
                                   updated_at)
                                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                RETURNING id
                                """)
                        .params(
                                data.event(source).getId(),
                                through.getId(),
                                through.getDestination().getId(),
                                state,
                                attempts.length,
                                state.equals("PENDING") || state.equals("RETRYING")
                                        ? changed.plusSeconds(600).atOffset(ZoneOffset.UTC)
                                        : null,
                                last == null ? null : last.status(),
                                lastError,
                                (attempts.length == 0 ? T : attempts[0].at())
                                        .minusSeconds(1)
                                        .atOffset(ZoneOffset.UTC),
                                changed.atOffset(ZoneOffset.UTC))
                        .query(UUID.class)
                        .single();
        for (int number = 1; number <= attempts.length; number++) {
            Attempt attempt = attempts[number - 1];
            jdbc.sql(
                            """
                            INSERT INTO delivery_attempts
                              (delivery_id, attempt_number, attempted_at, status_code,
                               duration_ms, response_headers, error, ack_status, acked_at)
                            VALUES (?, ?, ?, ?, 12, ? ::jsonb, ?, ?, ?)
                            """)
                    .params(
                            id,
                            number,
                            attempt.at().atOffset(ZoneOffset.UTC),
                            attempt.status(),
                            attempt.headers(),
                            attempt.error(),
                            attempt.ackStatus(),
                            attempt.ackStatus() == null
                                    ? null
                                    : attempt.at().plusSeconds(5).atOffset(ZoneOffset.UTC))
                    .update();
        }
        return id;
    }

    private MvcTestResult diagnosis(UUID deliveryId) {
        return TestAdmin.signedIn(
                        mvc.get().uri("/api/deliveries/{id}/diagnosis", deliveryId), session)
                .exchange();
    }

    /** The diagnosis of a delivery that must be answered. */
    private JsonNode diagnosed(UUID deliveryId) {
        MvcTestResult result = diagnosis(deliveryId);
        assertThat(result).as("the delivery is diagnosed").hasStatus(HttpStatus.OK);
        return bodyOf(result);
    }

    private static Instant timeOf(JsonNode diagnosis, String field) {
        return Instant.parse(diagnosis.get(field).asString());
    }

    private static List<String> evidenceOf(JsonNode diagnosis) {
        return textsOf(diagnosis.get("evidence"));
    }

    private static List<String> textsOf(JsonNode list) {
        List<String> texts = new ArrayList<>();
        list.forEach(text -> texts.add(text.asString()));
        return texts;
    }

    /** What the database would do for the question of the method. */
    private String planOf(Method method) {
        String question =
                method.getAnnotation(Query.class)
                        .value()
                        .replace(":destinationId", "'0193a6b2-7c1e-7000-8000-000000000001'")
                        .replace(":notAfter", "TIMESTAMPTZ '2026-03-01T13:00:00Z'")
                        .replace(":after", "TIMESTAMPTZ '2026-03-01T12:00:00Z'")
                        .replace(":upTo", "TIMESTAMPTZ '2026-03-01T13:00:00Z'")
                        .replace(":limit", "1000");
        return new TransactionTemplate(transactions)
                .execute(transaction -> {
                    jdbc.sql("SET LOCAL enable_seqscan = off").update();
                    return String.join(
                            "\n", jdbc.sql("EXPLAIN " + question).query(String.class).list());
                });
    }
}
