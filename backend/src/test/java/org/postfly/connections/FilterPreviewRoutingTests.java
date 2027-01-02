package org.postfly.connections;

import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.bodyOf;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.destinations.Destination;
import org.postfly.sources.Source;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A test of filter rules says what routing does: for rules and webhooks made up at random, the
 * events that a preview counts as matched are those that routing gave a pending delivery through a
 * connection with the same rules, and the others those that it filtered.
 *
 * <p>The webhooks are sent to the URL of the source, as a sender sends them, and routed as every
 * webhook is. The rules and the webhooks come from a few names and values, so that they meet: most
 * rules match some of the webhooks and not others. The seed is fixed, so that a failure comes back.
 */
@IntegrationTest
class FilterPreviewRoutingTests {

    private static final long SEED = 20270102L;
    private static final int ROUNDS = 40;
    private static final int CONNECTIONS = 5;

    /** Each kind of sample holds this many ids, so that the samples show every webhook. */
    private static final int WEBHOOKS = FilterPreview.SAMPLE_IDS;

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private static final List<String> PATHS =
            List.of(
                    "$.type",
                    "$.amount",
                    "$.data.status",
                    "$.tags",
                    "$.items[0].sku",
                    "$.items[-1].sku",
                    "$['content-type']",
                    "$",
                    "$.missing");
    private static final List<String> HEADERS = List.of("X-Kind", "x-kind", "X-Count", "X-Absent");
    private static final List<String> OPERATORS =
            List.of("eq", "neq", "in", "contains", "exists", "gt", "gte", "lt", "lte");
    private static final List<Object> VALUES =
            List.of("paid", "refunded", "open", "a", "x", 1000, 1, 0, true, false, "1000");
    private static final List<String> TEXTS = List.of("push", "release", "5", "10", "a");
    private static final List<Double> NUMBERS = List.of(0.0, 5.0, 999.0, 1000.0, 1000.5);

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    private final Random random = new Random(SEED);
    private Cookie session;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
    }

    @Test
    void previewMatchesWhatRoutingDidWithTheSameRulesAndEvents() {
        Destination destination = data.destination();
        int matched = 0;
        int filtered = 0;
        int mixed = 0;
        for (int round = 0; round < ROUNDS; round++) {
            Source source = data.source("shop-" + round);
            List<JsonNode> ruleSets = new ArrayList<>();
            List<UUID> connections = new ArrayList<>();
            for (int i = 0; i < CONNECTIONS; i++) {
                JsonNode rules = rules();
                ruleSets.add(rules);
                connections.add(data.connection(source, destination, rules, true).getId());
            }
            for (int i = 0; i < WEBHOOKS; i++) {
                send(source.getSlug());
            }

            for (int i = 0; i < CONNECTIONS; i++) {
                Map<String, Set<UUID>> routed = routed(connections.get(i));
                JsonNode preview = preview(source.getId(), ruleSets.get(i));
                String what = "round %d, the rules %s".formatted(round, ruleSets.get(i));

                assertThat(preview.get("evaluated").asInt()).as(what).isEqualTo(WEBHOOKS);
                assertThat(ids(preview.get("sampleMatchedIds")))
                        .as(what)
                        .isEqualTo(routed.getOrDefault("PENDING", Set.of()));
                assertThat(ids(preview.get("sampleUnmatchedIds")))
                        .as(what)
                        .isEqualTo(routed.getOrDefault("FILTERED", Set.of()));
                assertThat(preview.get("matched").asInt())
                        .as(what)
                        .isEqualTo(routed.getOrDefault("PENDING", Set.of()).size());
                int some = preview.get("matched").asInt();
                matched += some;
                filtered += WEBHOOKS - some;
                if (some > 0 && some < WEBHOOKS) {
                    mixed++;
                }
            }
        }
        assertThat(matched).as("the events that rules matched").isGreaterThan(250);
        assertThat(filtered).as("the events that rules filtered").isGreaterThan(250);
        assertThat(mixed)
                .as("the rules that matched some of the events of their round and not others")
                .isGreaterThan(30);
    }

    /** One to three rules, each of which can be saved. */
    private JsonNode rules() {
        ArrayNode rules = JSON.arrayNode();
        // Mostly one: each rule more lets fewer webhooks through.
        int count = random.nextInt(4) == 0 ? 2 + random.nextInt(2) : 1;
        for (int i = 0; i < count; i++) {
            rules.add(rule());
        }
        return rules;
    }

    private ObjectNode rule() {
        ObjectNode rule = JSON.objectNode();
        boolean header = random.nextInt(3) == 0;
        if (header) {
            rule.put("header", pick(HEADERS));
        } else {
            rule.put("path", pick(PATHS));
        }
        String op = pick(OPERATORS);
        rule.put("op", op);
        switch (op) {
            case "eq", "neq", "contains" -> rule.set("value", header ? text() : value());
            case "in" -> {
                ArrayNode values = rule.putArray("value");
                for (int i = 0, n = 1 + random.nextInt(3); i < n; i++) {
                    values.add(header ? text() : value());
                }
            }
            case "exists" -> {
                int choice = random.nextInt(3);
                if (choice < 2) {
                    rule.put("value", choice == 0);
                }
            }
            default -> rule.put("value", pick(NUMBERS));
        }
        return rule;
    }

    private JsonNode value() {
        if (random.nextInt(10) == 0) {
            return JSON.nullNode();
        }
        return switch (pick(VALUES)) {
            case String text -> JSON.stringNode(text);
            case Integer number -> JSON.numberNode(number);
            case Boolean truth -> JSON.booleanNode(truth);
            default -> throw new IllegalStateException();
        };
    }

    private JsonNode text() {
        return JSON.stringNode(pick(TEXTS));
    }

    /** A webhook with a body and headers made up from the names and values of the rules. */
    private void send(String slug) {
        MockMvcTester.MockMvcRequestBuilder request =
                mvc.post()
                        .uri("/in/" + slug)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body());
        if (random.nextBoolean()) {
            // Sent twice, the first value counts.
            String kind = pick(TEXTS);
            request.header("X-Kind", random.nextBoolean() ? kind : kind.toUpperCase());
            if (random.nextInt(4) == 0) {
                request.header("X-Kind", pick(TEXTS));
            }
        }
        if (random.nextBoolean()) {
            request.header("X-Count", random.nextInt(4) == 0 ? "many" : pick(TEXTS));
        }
        assertThat(request.exchange()).as("the webhook is taken").hasStatus(HttpStatus.OK);
    }

    private String body() {
        switch (random.nextInt(12)) {
            case 0:
                return "not JSON";
            case 1:
                return "[\"paid\", 1000]";
            case 2:
                return "\"paid\"";
            default:
                break;
        }
        ObjectNode body = JSON.objectNode();
        maybe(body, "type", List.<Object>of("paid", "refunded", "Paid", 1, "open"));
        maybe(body, "amount", List.<Object>of(0, 999, 1000, 1000.0, 1000.5, "1000", 5));
        if (random.nextBoolean()) {
            ObjectNode inside = body.putObject("data");
            maybe(inside, "status", List.<Object>of("open", "closed", "a", 5));
        }
        int tags = random.nextInt(4);
        if (tags == 1) {
            body.put("tags", "xa");
        } else if (tags > 1) {
            ArrayNode list = body.putArray("tags");
            for (int i = 0, n = random.nextInt(3); i < n; i++) {
                list.add(value());
            }
        }
        if (random.nextBoolean()) {
            ArrayNode items = body.putArray("items");
            for (int i = 0, n = random.nextInt(3); i < n; i++) {
                maybe(items.addObject(), "sku", List.<Object>of("x", "a", 1000));
            }
        }
        maybe(body, "content-type", List.<Object>of("push", "5"));
        return body.toString();
    }

    /** Sets the field to one of the values, to {@code null}, or leaves it out. */
    private void maybe(ObjectNode object, String field, List<Object> values) {
        int choice = random.nextInt(values.size() + 2);
        if (choice == values.size()) {
            object.putNull(field);
        } else if (choice < values.size()) {
            switch (values.get(choice)) {
                case String text -> object.put(field, text);
                case Integer number -> object.put(field, number);
                case Double number -> object.put(field, number);
                default -> throw new IllegalStateException();
            }
        }
    }

    private <T> T pick(List<T> from) {
        return from.get(random.nextInt(from.size()));
    }

    /** The events that routing gave a delivery through the connection, by its state. */
    private Map<String, Set<UUID>> routed(UUID connectionId) {
        return jdbc
                .sql("SELECT state, event_id FROM deliveries WHERE connection_id = ?")
                .param(connectionId)
                .query((rows, number) ->
                        Map.entry(rows.getString("state"), rows.getObject("event_id", UUID.class)))
                .list()
                .stream()
                .collect(
                        Collectors.groupingBy(
                                Map.Entry::getKey,
                                Collectors.mapping(
                                        Map.Entry::getValue,
                                        Collectors.toCollection(TreeSet::new))));
    }

    private JsonNode preview(UUID sourceId, JsonNode rules) {
        MvcTestResult result =
                TestAdmin.signedIn(mvc.post().uri("/api/connections/test-filter"), session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"sourceId\": \"%s\", \"filterRules\": %s, \"sampleSize\": %d}"
                                        .formatted(sourceId, rules, WEBHOOKS))
                        .exchange();
        assertThat(result).as("the preview of %s", rules).hasStatus(HttpStatus.OK);
        return bodyOf(result);
    }

    private static Set<UUID> ids(JsonNode list) {
        Set<UUID> ids = new TreeSet<>();
        list.forEach(id -> ids.add(UUID.fromString(id.asString())));
        return ids;
    }
}
