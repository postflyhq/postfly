package org.postfly.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.assertRefused;
import static org.postfly.ApiAnswers.bodyOf;

import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.connections.Connection;
import org.postfly.events.Event;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The audit log over HTTP: what it shows of an entry, its order, what limits it, its pages. */
@IntegrationTest
class AuditEndpointTests {

    private static final Instant NOON = Instant.parse("2026-03-01T12:00:00Z");

    private static final UUID USER = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000a1");
    private static final UUID KEY = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000a2");
    private static final UUID SOURCE = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000b1");
    private static final UUID EVENT = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000c1");
    private static final UUID OTHER_EVENT = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000c2");
    private static final UUID DELIVERY = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000d1");

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    private Cookie session;

    @BeforeEach
    void setUp() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
        // Without the entry of the setup: each test writes the entries that it reads.
        jdbc.sql("DELETE FROM audit_log").update();
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void entryHasWhoDidWhatToWhichThingWhenAndWhatCameOfIt() {
        UUID id =
                entry(
                        NOON,
                        "api_key",
                        KEY,
                        "pf_Ab12Cd34",
                        "delivery.retry",
                        "delivery",
                        DELIVERY,
                        "ok",
                        "{\"eventId\": \"%s\", \"retryId\": \"%s\"}".formatted(EVENT, DELIVERY));

        JsonNode page = list("");

        assertThat(page.get("nextCursor").isNull()).isTrue();
        assertThat(page.get("items"))
                .containsExactly(
                        JsonMapper.shared()
                                .readTree(
                                        """
                                        {"id": "%s", "at": "2026-03-01T12:00:00Z",
                                         "actorType": "api_key", "actorId": "%s",
                                         "actorLabel": "pf_Ab12Cd34", "action": "delivery.retry",
                                         "targetType": "delivery", "targetId": "%s",
                                         "result": "ok",
                                         "details": {"eventId": "%s", "retryId": "%s"}}
                                        """
                                                .formatted(id, KEY, DELIVERY, EVENT, DELIVERY)));
    }

    @Test
    void entryOfASignInThatFailedForNoAccountHasNobody() {
        entry(NOON, "user", null, null, "user.sign_in", "user", null, "denied", "{}");

        JsonNode entry = list("").get("items").get(0);

        assertThat(entry.get("actorId").isNull()).isTrue();
        assertThat(entry.get("actorLabel").isNull()).isTrue();
        assertThat(entry.get("targetId").isNull()).isTrue();
    }

    @Test
    void entriesAreTheNewestFirstAndOfOneTimeByTheirIds() {
        List<UUID> ids = new ArrayList<>();
        for (int minutes : new int[] {3, 1, 2, 2, 0}) {
            ids.add(ok(NOON.plusSeconds(60L * minutes), "source.update", "source", SOURCE));
        }

        List<String> listed = idsOf(list(""));

        String later = max(ids.get(2), ids.get(3));
        String earlier = later.equals(ids.get(2).toString()) ? "" + ids.get(3) : "" + ids.get(2);
        assertThat(listed)
                .containsExactly("" + ids.get(0), later, earlier, "" + ids.get(1), "" + ids.get(4));
    }

    @Test
    void pagesGoOnWhereThePageBeforeEnded() {
        List<String> all = new ArrayList<>();
        for (int minutes = 0; minutes < 5; minutes++) {
            all.add(0, "" + ok(NOON.plusSeconds(60L * minutes), "source.update", "source", SOURCE));
        }

        List<String> seen = new ArrayList<>();
        String cursor = null;
        List<Integer> sizes = new ArrayList<>();
        do {
            JsonNode page = list(cursor == null ? "?limit=2" : "?limit=2&cursor=" + cursor);
            sizes.add(page.get("items").size());
            seen.addAll(idsOf(page));
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asString();
        } while (cursor != null);

        assertThat(sizes).containsExactly(2, 2, 1);
        assertThat(seen).isEqualTo(all);
    }

    /** A page that comes out even has no page after it. */
    @Test
    void lastPageThatIsFullHasNoCursor() {
        ok(NOON, "source.update", "source", SOURCE);
        ok(NOON.plusSeconds(60), "source.update", "source", SOURCE);

        assertThat(list("?limit=2").get("nextCursor").isNull()).isTrue();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "?actorType=api_key | refusal",
                "?action=source.delete | deletion",
                "?targetType=destination | pause",
                "?targetId=0193a6b2-7c1e-7000-8000-0000000000b2 | deletion",
                "?result=denied | refusal",
                "?from=2026-03-01T12:02:00Z&to=2026-03-01T12:03:00Z | deletion",
                "?actorType=user&result=ok | pause, deletion, change",
                "?action=source.delete&result=denied | ",
            })
    void parametersNarrowTheList(String query, @Nullable String expected) {
        Map<String, UUID> ids = new HashMap<>();
        ids.put("change", ok(NOON, "source.update", "source", SOURCE));
        ids.put(
                "refusal",
                entry(
                        NOON.plusSeconds(60),
                        "api_key",
                        KEY,
                        "pf_x",
                        "read",
                        null,
                        null,
                        "denied",
                        "{}"));
        ids.put(
                "deletion",
                ok(
                        NOON.plusSeconds(120),
                        "source.delete",
                        "source",
                        UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000b2")));
        ids.put("pause", ok(NOON.plusSeconds(180), "destination.pause", "destination", SOURCE));

        List<String> names = expected == null ? List.of() : List.of(expected.split(", "));
        assertThat(idsOf(list(query)))
                .as(query)
                .isEqualTo(names.stream().map(name -> "" + ids.get(name)).toList());
    }

    /**
     * The page of an event asks once for what was done to it and to its deliveries: also for a
     * refused retry, which names the delivery and not its event.
     */
    @Test
    void entriesOfAnEventAreThoseAboutItAndAboutItsDeliveries() {
        Source source = data.source("orders");
        Connection connection = data.connection(source, data.destination());
        Event event = data.event(source);
        Event other = data.event(source);
        UUID delivery = data.delivery(event, connection).getId();
        UUID otherDelivery = data.delivery(other, connection).getId();

        UUID replay = ok(NOON, "event.replay", "event", event.getId());
        UUID retry =
                entry(
                        NOON.plusSeconds(60),
                        "user",
                        USER,
                        "admin@example.test",
                        "delivery.retry",
                        "delivery",
                        delivery,
                        "ok",
                        "{\"eventId\": \"%s\"}".formatted(event.getId()));
        UUID refused =
                entry(
                        NOON.plusSeconds(120),
                        "api_key",
                        KEY,
                        "pf_x",
                        "delivery.retry",
                        "delivery",
                        delivery,
                        "denied",
                        "{\"operation\": \"retryDelivery\", \"scope\": \"write\"}");
        ok(NOON.plusSeconds(180), "event.replay", "event", other.getId());
        ok(NOON.plusSeconds(240), "delivery.retry", "delivery", otherDelivery);
        // Another kind of thing with the same id is another thing.
        ok(NOON.plusSeconds(300), "source.update", "source", event.getId());
        ok(NOON.plusSeconds(360), "destination.update", "destination", delivery);

        assertThat(idsOf(list("?event=" + event.getId())))
                .containsExactly("" + refused, "" + retry, "" + replay);
        assertThat(idsOf(list("?event=" + event.getId() + "&action=event.replay")))
                .containsExactly("" + replay);
        assertThat(idsOf(list("?event=" + event.getId() + "&result=denied")))
                .containsExactly("" + refused);
    }

    @Test
    void valueThatFitsNothingGivesAnEmptyList() {
        ok(NOON, "source.update", "source", SOURCE);

        assertThat(list("?event=" + OTHER_EVENT).get("items")).isEmpty();
        assertThat(list("?targetId=" + OTHER_EVENT).get("items")).isEmpty();
        assertThat(list("?from=2027-01-01T00:00:00Z").get("items")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "?actorType=robot | actorType",
                "?action=source.fly | action",
                "?targetType=thing | targetType",
                "?result=maybe | result",
            })
    void valueThatIsNoneOfTheValuesIsRefused(String query, String parameter) {
        String values =
                switch (parameter) {
                    case "actorType" ->
                            Arrays.stream(ActorType.values())
                                    .map(ActorType::value)
                                    .collect(Collectors.joining(", "));
                    case "action" ->
                            Arrays.stream(AuditAction.values())
                                    .map(AuditAction::value)
                                    .collect(Collectors.joining(", "));
                    case "targetType" ->
                            Arrays.stream(TargetType.values())
                                    .map(TargetType::value)
                                    .collect(Collectors.joining(", "));
                    default ->
                            Arrays.stream(AuditResult.values())
                                    .map(AuditResult::value)
                                    .collect(Collectors.joining(", "));
                };

        assertRefused(
                ask(query),
                parameter,
                "The value of %s must be one of %s.".formatted(parameter, values));
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "?targetId=x | targetId | The value of targetId must be an id.",
                "?event=x | event | The value of event must be an id.",
                "?cursor=no | cursor | The value of cursor must be the nextCursor of the page"
                        + " before.",
                "?limit=0 | limit | The value of limit must be a whole number from 1 to 200.",
                "?limit=201 | limit | The value of limit must be a whole number from 1 to 200.",
            })
    void valueThatCannotBeUsedIsRefused(String query, String parameter, String message) {
        assertRefused(ask(query), parameter, message);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "?eventId=0193a6b2-7c1e-7000-8000-0000000000c1 | eventId",
                "?actor=user | actor",
                "?since=2026-03-01T12:00:00Z | since",
            })
    void parameterThatTheListDoesNotTakeIsRefusedByItsName(String query, String parameter) {
        assertRefused(
                ask(query),
                parameter,
                "The request has a parameter that this URL does not take. It takes: action,"
                        + " actorType, cursor, event, from, limit, result, targetId, targetType,"
                        + " to.");
    }

    @ParameterizedTest
    @CsvSource({"?result=ok&result=denied, result", "?action=read&limit=5&action=read, action"})
    void parameterThatIsThereTwiceIsRefused(String query, String parameter) {
        assertRefused(ask(query), parameter, "The request can have %s once.".formatted(parameter));
    }

    @Test
    void timeWithoutItsTimeZoneIsRefused() {
        assertRefused(
                ask("?from=2026-03-01T12:00:00"),
                "from",
                "The value of from must be a time with its time zone, such as"
                        + " 2026-01-31T12:00:00Z.");
    }

    private MvcTestResult ask(String query) {
        return TestAdmin.signedIn(mvc.get().uri("/api/audit-log" + query), session).exchange();
    }

    private JsonNode list(String query) {
        MvcTestResult result = ask(query);
        assertThat(result).as(query).hasStatusOk();
        return bodyOf(result);
    }

    private static List<String> idsOf(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.get("items").forEach(entry -> ids.add(entry.get("id").asString()));
        return ids;
    }

    private static String max(UUID a, UUID b) {
        return (a.compareTo(b) > 0 ? a : b).toString();
    }

    /** An entry of the admin, of a change that was done. */
    private UUID ok(Instant at, String action, String targetType, UUID targetId) {
        return entry(
                at, "user", USER, "admin@example.test", action, targetType, targetId, "ok", "{}");
    }

    private UUID entry(
            Instant at,
            String actorType,
            @Nullable UUID actorId,
            @Nullable String actorLabel,
            String action,
            @Nullable String targetType,
            @Nullable UUID targetId,
            String result,
            String details) {
        return jdbc.sql(
                        """
                        INSERT INTO audit_log (at, actor_type, actor_id, actor_label, action,
                                               target_type, target_id, result, details)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                        RETURNING id
                        """)
                .params(
                        Timestamp.from(at),
                        actorType,
                        actorId,
                        actorLabel,
                        action,
                        targetType,
                        targetId,
                        result,
                        details)
                .query(UUID.class)
                .single();
    }
}
