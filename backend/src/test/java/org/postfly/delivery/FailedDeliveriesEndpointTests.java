package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.bodyOf;
import static org.postfly.ApiAnswers.textOf;
import static org.postfly.delivery.DeliveryStories.T;
import static org.postfly.delivery.DeliveryStories.at;
import static org.postfly.delivery.DeliveryStories.guideToDeliveries;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.connections.Connection;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The failed deliveries of each destination, grouped by why they failed, over HTTP: which
 * deliveries count, how they are grouped, the scope of each group and the order. The rows are
 * stored as the worker leaves them, at moments of the test's choosing. These tests commit their
 * rows and clean up afterwards.
 */
@IntegrationTest
class FailedDeliveriesEndpointTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    private Cookie session;
    private Source source;
    private Connection connection;
    private DeliveryStories stories;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        source = data.source("orders");
        connection = data.connection(source, data.destination());
        stories = new DeliveryStories(jdbc, data, source);
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void nothingThatFailedIsAnEmptyList() {
        stories.stored(connection, "SUCCEEDED", at(0, 200));
        stories.stored(connection, "RETRYING", at(10, 500));

        MvcTestResult result = failed();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(textOf(result)).isEqualTo("{\"total\":0,\"byDestination\":[]}");
    }

    // The groups

    @Test
    void deliveriesAreGroupedByTheCategoryOfTheirLatestAttempt() {
        stories.stored(connection, "FAILED", at(10, 401), at(20, 500));
        stories.stored(connection, "FAILED", at(30, 502));
        stories.stored(connection, "FAILED", at(40, 503));
        stories.stored(connection, "FAILED", at(50, 408));
        stories.stored(
                connection, "FAILED", at(60, null, "The destination did not answer within 10 ms."));

        JsonNode destination = failedAt(connection);

        assertThat(destination.get("count").longValue()).isEqualTo(5);
        assertThat(groupsOf(destination))
                .containsExactly("server_error destination 3", "timeout destination 2");
        JsonNode serverErrors = destination.get("groups").get(0);
        assertThat(timeOf(serverErrors, "firstFailedAt")).isEqualTo(T.plusSeconds(20));
        assertThat(timeOf(serverErrors, "lastFailedAt")).isEqualTo(T.plusSeconds(40));
    }

    @Test
    void failedAcknowledgementsAreGroupedByWhatCameOfThem() {
        stories.stored(connection, "FAILED", AckService.FAILED_ERROR, at(10, 202));
        stories.stored(connection, "FAILED", AckService.LATE_ERROR, at(20, 202));
        stories.stored(connection, "FAILED", AckService.LATE_ERROR, at(30, 202));

        assertThat(groupsOf(failedAt(connection)))
                .containsExactly("ack_timeout destination 2", "ack_failed destination 1");
    }

    // The scope of a group

    /**
     * Deliveries that failed while another one got through are about themselves. Those that failed
     * after it, with none getting through meanwhile, are about the destination, also when one gets
     * through again afterwards.
     */
    @Test
    void groupThatFailedWhileAnotherDeliveryGotThroughIsOfTheEvent() {
        stories.stored(connection, "FAILED", at(10, 401), at(70, 401), at(130, 401));
        stories.stored(connection, "SUCCEEDED", at(40, 200));
        stories.stored(connection, "FAILED", at(200, 500));
        stories.stored(connection, "FAILED", at(210, 500), at(300, 500));
        stories.stored(connection, "SUCCEEDED", at(400, 200));

        assertThat(groupsOf(failedAt(connection)))
                .containsExactly("server_error destination 2", "auth_rejected event 1");
    }

    @Test
    void loneFailureAtItsDestinationIsTheCategorysToSay() {
        Connection payload = connectionTo("https://payload.example.test/hooks");
        Connection server = connectionTo("https://server.example.test/hooks");
        Connection ack = connectionTo("https://ack.example.test/hooks");
        stories.stored(payload, "FAILED", at(10, 422));
        stories.stored(server, "FAILED", at(20, 503));
        stories.stored(ack, "FAILED", AckService.FAILED_ERROR, at(30, 202));

        assertThat(groupsOf(failedAt(payload))).containsExactly("payload_rejected event 1");
        assertThat(groupsOf(failedAt(server))).containsExactly("server_error destination 1");
        assertThat(groupsOf(failedAt(ack))).containsExactly("ack_failed event 1");
    }

    @Test
    void loneFailureBesideOtherFailuresAtItsDestinationIsOfTheDestination() {
        stories.stored(connection, "FAILED", at(10, 422));
        stories.stored(connection, "FAILED", at(20, 404));

        assertThat(groupsOf(failedAt(connection)))
                .containsExactly("not_found destination 1", "payload_rejected destination 1");
    }

    // What counts, and the order

    /**
     * It counts what the stats count as failed, destination by destination and in their order: a
     * delivery that a retry repeats, one that is tried again and one that got through are not
     * counted.
     */
    @Test
    void itCountsWhatTheStatsCountAsFailedInTheirOrder() {
        Connection second = connectionTo("https://second.example.test/hooks");
        Connection third = connectionTo("https://third.example.test/hooks");
        for (int seconds = 0; seconds < 3; seconds++) {
            stories.stored(connection, "FAILED", at(seconds, 500));
        }
        stories.retryOf(stories.stored(connection, "FAILED", at(5, 500)));
        stories.stored(connection, "RETRYING", at(6, 500));
        stories.stored(second, "FAILED", at(10, 404));
        stories.stored(second, "FAILED", at(11, 429));
        stories.stored(second, "SUCCEEDED", at(12, 200));
        stories.stored(third, "FAILED", at(20, 401));
        stories.stored(third, "FAILED", at(21, 403));

        JsonNode answer = bodyOf(failed());
        JsonNode stats =
                bodyOf(TestAdmin.signedIn(mvc.get().uri("/api/stats"), session).exchange());

        JsonNode counted = stats.get("failed");
        assertThat(answer.get("total")).isEqualTo(counted.get("total"));
        assertThat(answer.get("total").longValue()).isEqualTo(7);
        List<String> byTheStats = new ArrayList<>();
        counted.get("byDestination")
                .forEach(row ->
                        byTheStats.add(
                                row.get("destinationId").asString()
                                        + " "
                                        + row.get("count").longValue()
                                        + " "
                                        + row.get("firstFailedAt").asString()
                                        + " "
                                        + row.get("lastFailedAt").asString()));
        List<String> byGroups = new ArrayList<>();
        answer.get("byDestination")
                .forEach(row ->
                        byGroups.add(
                                row.get("destinationId").asString()
                                        + " "
                                        + row.get("count").longValue()
                                        + " "
                                        + earliest(row.get("groups"))
                                        + " "
                                        + latest(row.get("groups"))));
        assertThat(byGroups).isEqualTo(byTheStats);
        assertThat(groupsOf(failedAt(connection))).containsExactly("server_error destination 3");
        assertThat(groupsOf(failedAt(third))).containsExactly("auth_rejected destination 2");
    }

    // The guide

    /**
     * The example of the guide is what the API answers for the story that it tells: 37 deliveries
     * that a destination refused after its last success, one that it did not take before that
     * success, and 3 that timed out at another destination.
     */
    @Test
    void exampleOfTheGuideIsWhatTheApiAnswers() {
        JsonNode example =
                JSON.readTree(
                        guideToDeliveries()
                                .codeBlocks("### The failed deliveries by why they failed", "json")
                                .getFirst());
        stories.stored(connection, "FAILED", at(-600, 422), at(300, 422));
        stories.stored(connection, "SUCCEEDED", at(0, 200));
        for (int seconds = 1; seconds <= 37; seconds++) {
            stories.stored(connection, "FAILED", at(seconds, 401));
        }
        Connection slow = connectionTo("https://slow.example.test/hooks");
        for (int seconds = 10; seconds <= 30; seconds += 10) {
            stories.stored(slow, "FAILED", at(seconds, 408));
        }

        JsonNode answer = bodyOf(failed());

        assertThat(shapeOf(answer)).isEqualTo(shapeOf(example));
        assertThat(answer.get("total")).isEqualTo(example.get("total"));
        for (int row = 0; row < example.get("byDestination").size(); row++) {
            JsonNode said = example.get("byDestination").get(row);
            JsonNode got = answer.get("byDestination").get(row);
            assertThat(got.get("count")).isEqualTo(said.get("count"));
            assertThat(groupsOf(got)).isEqualTo(groupsOf(said));
            assertThat(UUID.fromString(said.get("destinationId").asString())).isNotNull();
            said.get("groups")
                    .forEach(group -> {
                        assertThat(timeOf(group, "firstFailedAt"))
                                .isBeforeOrEqualTo(timeOf(group, "lastFailedAt"));
                    });
        }
    }

    // Helpers

    private Connection connectionTo(String url) {
        return data.connection(source, data.destination(url));
    }

    private MvcTestResult failed() {
        return TestAdmin.signedIn(mvc.get().uri("/api/deliveries/failed"), session).exchange();
    }

    /** The row of the destination of the connection, which must be there. */
    private JsonNode failedAt(Connection through) {
        MvcTestResult result = failed();
        assertThat(result).as("the failed deliveries are listed").hasStatus(HttpStatus.OK);
        String id = through.getDestination().getId().toString();
        for (JsonNode row : bodyOf(result).get("byDestination")) {
            if (row.get("destinationId").asString().equals(id)) {
                return row;
            }
        }
        throw new AssertionError("No row for the destination " + id);
    }

    /** The groups of a row, each as its category, its scope and its count. */
    private static List<String> groupsOf(JsonNode row) {
        List<String> groups = new ArrayList<>();
        row.get("groups")
                .forEach(group ->
                        groups.add(
                                group.get("category").asString()
                                        + " "
                                        + group.get("scope").asString()
                                        + " "
                                        + group.get("count").longValue()));
        return groups;
    }

    private static Instant timeOf(JsonNode node, String field) {
        return Instant.parse(node.get(field).asString());
    }

    private static String earliest(JsonNode groups) {
        Instant earliest = null;
        for (JsonNode group : groups) {
            Instant at = timeOf(group, "firstFailedAt");
            earliest = earliest == null || at.isBefore(earliest) ? at : earliest;
        }
        return String.valueOf(earliest);
    }

    private static String latest(JsonNode groups) {
        Instant latest = null;
        for (JsonNode group : groups) {
            Instant at = timeOf(group, "lastFailedAt");
            latest = latest == null || at.isAfter(latest) ? at : latest;
        }
        return String.valueOf(latest);
    }

    /** The names of the fields of an answer, of its rows and of their groups. */
    private static List<String> shapeOf(JsonNode answer) {
        List<String> names = new ArrayList<>(answer.propertyNames());
        JsonNode row = answer.get("byDestination").get(0);
        names.addAll(row.propertyNames());
        names.addAll(row.get("groups").get(0).propertyNames());
        return names;
    }
}
