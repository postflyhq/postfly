package org.postfly.connections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.bodyOf;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.ApiAnswers;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.audit.AuditEntries;
import org.postfly.common.Header;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * A test of filter rules against the recent events of a source, over HTTP: what it counts, which
 * events it shows, what it refuses, and that it saves nothing. That it says what routing does is
 * held in {@link FilterPreviewRoutingTests}.
 */
@IntegrationTest
class FilterPreviewTests {

    private static final String URL = "/api/connections/test-filter";
    private static final String UNKNOWN_ID = "0193a6b2-7c1e-7000-8000-000000000001";
    private static final String PAID =
            "[{\"path\": \"$.type\", \"op\": \"eq\", \"value\": \"paid\"}]";

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    private Cookie session;
    private Source source;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        source = data.source("orders");
    }

    @Test
    void countsTheRecentEventsThatMatchAndShowsTheMostRecentOfEachKindFirst() {
        List<UUID> paid = new ArrayList<>();
        List<UUID> refunded = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            paid.addFirst(event(source, "{\"type\": \"paid\", \"n\": %d}".formatted(i)));
            if (i < 3) {
                refunded.addFirst(event(source, "{\"type\": \"refunded\"}"));
            }
        }
        // Another source's events are not the source's.
        event(data.source("other"), "{\"type\": \"paid\"}");

        JsonNode preview = previewed(body(source.getId(), PAID, null));

        assertThat(preview.get("evaluated").asInt()).isEqualTo(15);
        assertThat(preview.get("matched").asInt()).isEqualTo(12);
        assertThat(ids(preview.get("sampleMatchedIds")))
                .as("up to %d, the most recent first", FilterPreview.SAMPLE_IDS)
                .isEqualTo(paid.subList(0, FilterPreview.SAMPLE_IDS));
        assertThat(ids(preview.get("sampleUnmatchedIds"))).isEqualTo(refunded);
    }

    @Test
    void readsAsManyOfTheMostRecentEventsAsTheRequestSaysAndAHundredIfItSaysNothing() {
        List<UUID> newestFirst = new ArrayList<>();
        // More than a hundred, and more than are read at a time.
        for (int i = 0; i < 105; i++) {
            newestFirst.addFirst(event(source, "{\"type\": \"paid\"}"));
        }

        JsonNode byDefault = previewed(body(source.getId(), "[]", null));
        JsonNode five = previewed(body(source.getId(), PAID, 5));
        JsonNode all = previewed(body(source.getId(), PAID, FilterPreview.MAX_SAMPLE_SIZE));

        assertThat(byDefault.get("evaluated").asInt()).isEqualTo(FilterPreview.DEFAULT_SAMPLE_SIZE);
        assertThat(byDefault.get("matched").asInt())
                .as("no rules let every event through")
                .isEqualTo(FilterPreview.DEFAULT_SAMPLE_SIZE);
        assertThat(five.get("evaluated").asInt()).isEqualTo(5);
        assertThat(ids(five.get("sampleMatchedIds"))).isEqualTo(newestFirst.subList(0, 5));
        assertThat(all.get("evaluated").asInt()).isEqualTo(105);
        assertThat(all.get("matched").asInt()).isEqualTo(105);
    }

    @Test
    void rulesLookAtTheHeadersAndTheBodyThatTheEventWasStoredWith() {
        UUID push =
                data.event(
                                source,
                                "POST",
                                List.of(new Header("X-GitHub-Event", "push")),
                                "not JSON".getBytes(StandardCharsets.UTF_8))
                        .getId();
        UUID release =
                data.event(
                                source,
                                "POST",
                                List.of(new Header("X-GitHub-Event", "release")),
                                "{\"ref\": \"main\"}".getBytes(StandardCharsets.UTF_8))
                        .getId();

        JsonNode byHeader =
                previewed(
                        body(
                                source.getId(),
                                "[{\"header\": \"x-github-event\", \"op\": \"eq\","
                                        + " \"value\": \"push\"}]",
                                null));
        JsonNode byAbsence =
                previewed(
                        body(
                                source.getId(),
                                "[{\"path\": \"$.ref\", \"op\": \"exists\", \"value\": false}]",
                                null));

        assertThat(ids(byHeader.get("sampleMatchedIds"))).containsExactly(push);
        assertThat(ids(byHeader.get("sampleUnmatchedIds"))).containsExactly(release);
        assertThat(ids(byAbsence.get("sampleMatchedIds")))
                .as("a body that is no JSON matches no rule with a path")
                .isEmpty();
        assertThat(byAbsence.get("evaluated").asInt()).isEqualTo(2);
    }

    @Test
    void sourceWithoutEventsHasNothingToCount() {
        JsonNode preview = previewed(body(source.getId(), "null", 10));

        assertThat(preview.toString())
                .isEqualTo(
                        "{\"evaluated\":0,\"matched\":0,\"sampleMatchedIds\":[],"
                                + "\"sampleUnmatchedIds\":[]}");
    }

    @Test
    void savesNothingAndNotesNothing() {
        event(source, "{\"type\": \"paid\"}");
        AuditEntries audit = new AuditEntries(jdbc);
        audit.added();

        previewed(body(source.getId(), PAID, null));

        assertThat(audit.added()).isEmpty();
        assertThat(count("connections")).isZero();
        assertThat(count("deliveries")).isZero();
    }

    @Test
    void keyThatMayOnlyReadMayAskAndAskingIsNotNoted() {
        event(source, "{\"type\": \"paid\"}");
        String key = TestAdmin.createKey(mvc, session, "read");
        AuditEntries audit = new AuditEntries(jdbc);
        audit.added();

        MvcTestResult result =
                mvc.post()
                        .uri(URL)
                        .header("Authorization", "Bearer " + key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(source.getId(), PAID, null))
                        .exchange();

        assertThat(result).hasStatus(HttpStatus.OK);
        assertThat(bodyOf(result).get("matched").asInt()).isEqualTo(1);
        assertThat(audit.added()).isEmpty();
    }

    @Test
    void refusesWhatCannotBeUsedAndSaysWhichField() {
        assertRefused(
                "{\"filterRules\": []}",
                "sourceId",
                "A test of filter rules needs a source. Send its id as sourceId.");
        assertRefused(
                "{\"sourceId\": null, \"filterRules\": []}",
                "sourceId",
                "A test of filter rules needs a source. Send its id as sourceId.");
        assertRefused(body(UNKNOWN_ID, "[]", null), "sourceId", "There is no source with this id.");
        assertRefused(
                body("not-an-id", "[]", null), "sourceId", "There is no source with this id.");
        assertRefused(
                "{\"sourceId\": \"%s\"}".formatted(source.getId()),
                "filterRules",
                "Send the filter rules to test as filterRules: a list of rules, which can be"
                        + " empty.");
        assertRefused(
                body(source.getId(), "[{\"path\": \"$.type\", \"op\": \"like\"}]", null),
                "filterRules",
                "Rule 1: \"op\" must be one of eq, neq, in, contains, exists, gt, gte, lt, lte.");
        assertRefused(
                body(source.getId(), "{\"path\": \"$.type\"}", null),
                "filterRules",
                "The value of filterRules must be a list.");
        for (String size : List.of("0", "501", "\"5\"", "2.5")) {
            assertRefused(
                    "{\"sourceId\": \"%s\", \"filterRules\": [], \"sampleSize\": %s}"
                            .formatted(source.getId(), size),
                    "sampleSize",
                    "The value of sampleSize must be a whole number from 1 to 500.");
        }
        assertRefused(
                "{\"sourceId\": \"%s\", \"filterRules\": [], \"rules\": []}"
                        .formatted(source.getId()),
                "rules",
                "The request has a field that this URL does not take. It takes: filterRules,"
                        + " sampleSize, sourceId.");
    }

    @Test
    void checksTheRulesAsThoseOfAConnection() {
        String tooMany =
                "["
                        + String.join(
                                ",", Collections.nCopies(101, PAID.substring(1, PAID.length() - 1)))
                        + "]";

        assertRefused(
                body(source.getId(), tooMany, null),
                "filterRules",
                "A connection can have up to 100 filter rules.");
        assertRefused(
                body(
                        source.getId(),
                        "[{\"path\": \"$.type\", \"op\": \"eq\", \"value\": \"a\\u0000\"}]",
                        null),
                "filterRules",
                ConnectionService.NUL_IN_RULES_MESSAGE);
    }

    private UUID event(Source of, String json) {
        return data.event(
                        of,
                        "POST",
                        List.of(new Header("Content-Type", "application/json")),
                        json.getBytes(StandardCharsets.UTF_8))
                .getId();
    }

    /**
     * @param rules the filter rules as JSON
     * @param sampleSize how many events, or {@code null} to leave the field out
     */
    private static String body(Object sourceId, String rules, Integer sampleSize) {
        return "{\"sourceId\": \"%s\", \"filterRules\": %s%s}"
                .formatted(
                        sourceId,
                        rules,
                        sampleSize == null ? "" : ", \"sampleSize\": " + sampleSize);
    }

    private MvcTestResult ask(String body) {
        return TestAdmin.signedIn(mvc.post().uri(URL), session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private JsonNode previewed(String body) {
        MvcTestResult result = ask(body);
        assertThat(result).as("the preview is answered").hasStatus(HttpStatus.OK);
        return bodyOf(result);
    }

    private void assertRefused(String body, String field, String message) {
        ApiAnswers.assertRefused(ask(body), field, message);
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private static List<UUID> ids(JsonNode list) {
        List<UUID> ids = new ArrayList<>();
        list.forEach(id -> ids.add(UUID.fromString(id.asString())));
        return ids;
    }
}
