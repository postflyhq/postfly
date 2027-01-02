package org.postfly.ai.redact;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.postfly.common.Header;
import org.postfly.common.RedactedHeaders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class WebhookSampleTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    private static final RedactedHeaders BY_DEFAULT =
            RedactedHeaders.parse(
                    "Authorization,Proxy-Authorization,Cookie,Set-Cookie,X-Hub-Signature,"
                            + "X-Hub-Signature-256,Stripe-Signature,Postfly-Signature");

    /** Values that no sample without values may have, in any form. */
    private static final String CUSTOMER = "Ottoline Quaywright";

    private static final String EMAIL = "ottoline@quaywright.test";
    private static final String ORDER = "order-7731-quay";
    private static final String TOPIC = "orders/quaywright";

    private static final List<Header> HEADERS =
            List.of(
                    new Header("Content-Type", "application/json"),
                    new Header("X-Shop-Topic", TOPIC),
                    new Header("x-shop-topic", "orders/second"),
                    new Header("Authorization", "Bearer quaywright-bearer"),
                    new Header("X-Shop-Hmac", "quaywright-hmac"),
                    new Header("X-Api-Key", "quaywright-key"),
                    new Header("X-Signed-By", "quaywright-signature"));

    private final Redactor shapeOnly = new Redactor(Redaction.shapeOnly(), BY_DEFAULT);
    private final Redactor withValues =
            new Redactor(
                    new Redaction(true, RedactPath.parseAll("$.customer.address")), BY_DEFAULT);

    @Test
    void sampleHasTheCountsOfWhatTheWebhooksHaveAndNoValue() {
        WebhookSample sample = new WebhookSample(shapeOnly, List.of("X-Signed-By"));
        sample.add(HEADERS, order(19.5, true), Optional.of("order.created"));
        sample.add(HEADERS, order(5, false), Optional.of("order.created"));
        sample.add(
                List.of(new Header("X-Shop-Topic", "refunds")),
                bytes("{\"refund\": {\"id\": \"" + ORDER + "\"}, \"amount\": \"5\"}"),
                Optional.of("refund.created"));
        sample.add(List.of(), bytes(CUSTOMER), Optional.empty());

        JsonNode json = sample.toJson();

        assertThat(json.get("webhooks").intValue()).isEqualTo(4);
        assertThat(json.get("eventTypes").toString())
                .isEqualTo(
                        "[{\"type\":\"order.created\",\"webhooks\":2},"
                                + "{\"type\":\"refund.created\",\"webhooks\":1}]");
        assertThat(json.get("headers").toString())
                .as("by the name that came first, once for each webhook, without a secret")
                .isEqualTo(
                        "[{\"name\":\"Content-Type\",\"webhooks\":2},"
                                + "{\"name\":\"X-Shop-Topic\",\"webhooks\":3}]");
        assertThat(json.get("bodies").toString())
                .isEqualTo("{\"json\":3,\"text\":1,\"binary\":0,\"empty\":0}");
        assertThat(pathsOf(json))
                .containsExactly(
                        "$ object 3",
                        "$.type string 2",
                        "$.amount number | string 3",
                        "$.paid boolean 2",
                        "$.customer object 2",
                        "$.customer.name string 2",
                        "$.customer.email string 2",
                        "$.customer.address object 2",
                        "$.customer.address.city string 2",
                        "$.items array(2-10) | array(0) 2",
                        "$.items[*] object 1",
                        "$.items[*].sku string | null 1",
                        "$.refund object 1",
                        "$.refund.id string 1");
        assertThat(json.has("note")).isFalse();
        String sent = JSON.writeValueAsString(json);
        assertThat(sent)
                .doesNotContain(CUSTOMER, EMAIL, ORDER, TOPIC, "19.5", "values", "quaywright");
    }

    @Test
    void valuesGoMaskedAndAFewOfEachWhenTheSettingsSaySo() {
        WebhookSample sample = new WebhookSample(withValues, List.of("X-Signed-By"));
        for (int i = 0; i < 7; i++) {
            sample.add(HEADERS, order(i, i % 2 == 0), Optional.empty());
        }

        JsonNode json = sample.toJson();
        JsonNode paths = byPath(json);

        assertThat(paths.get("$.type").get("values").toString()).isEqualTo("[\"orders/create\"]");
        assertThat(paths.get("$.amount").get("values").toString())
                .as("up to %d", WebhookSample.MAX_VALUES)
                .isEqualTo("[0,1,2,3,4]");
        assertThat(paths.get("$.customer.email").get("values").toString())
                .isEqualTo("[\"[email]\"]");
        assertThat(paths.get("$.customer.address").get("values").toString())
                .as("a place of the settings is replaced as a whole")
                .isEqualTo("[\"[redacted]\"]");
        assertThat(paths.get("$.customer.address.city").get("values")).isEmpty();
        assertThat(paths.get("$.items[*].sku").get("values").toString())
                .isEqualTo("[\"[secret]\",null]");
        assertThat(paths.get("$.items").get("values")).isEmpty();
        assertThat(json.get("headers").get(1).get("values").toString())
                .isEqualTo("[\"" + TOPIC + "\",\"orders/second\"]");
        assertThat(JSON.writeValueAsString(json))
                .doesNotContain(EMAIL, "Quayside", "quaywright-bearer", "quaywright-hmac");
    }

    @Test
    void typeOfAnEventGoesOnlyAsAShortNameAndMasked() {
        WebhookSample sample = new WebhookSample(shapeOnly, List.of());
        for (String type :
                List.of(
                        "payment_intent.amount_capturable_updated",
                        "issue_comment",
                        "ns:thing-done",
                        "two words",
                        "orders/create",
                        "ünïcode",
                        "x".repeat(65),
                        "<script>",
                        "Zq8Lw2Vx7Rp4Tn1Km6Bs3Hd9")) {
            sample.add(List.of(), bytes("{}"), Optional.of(type));
        }

        assertThat(sample.toJson().get("eventTypes").toString())
                .isEqualTo(
                        "[{\"type\":\"[secret]\",\"webhooks\":1},"
                                + "{\"type\":\"issue_comment\",\"webhooks\":1},"
                                + "{\"type\":\"ns:thing-done\",\"webhooks\":1},"
                                + "{\"type\":\"payment_intent.amount_capturable_updated\","
                                + "\"webhooks\":1}]");
    }

    @Test
    void typesOfEventsAfterTheFirstFiftyAreCounted() {
        WebhookSample sample = new WebhookSample(shapeOnly, List.of());
        for (int i = 0; i < WebhookSample.MAX_EVENT_TYPES + 3; i++) {
            sample.add(List.of(), bytes("{}"), Optional.of("type." + i));
        }
        sample.add(List.of(), bytes("{}"), Optional.of("type.0"));

        JsonNode json = sample.toJson();

        assertThat(json.get("eventTypes")).hasSize(WebhookSample.MAX_EVENT_TYPES);
        assertThat(json.get("eventTypes").get(0).toString())
                .isEqualTo("{\"type\":\"type.0\",\"webhooks\":2}");
        assertThat(json.get("webhooksOfOtherEventTypes").intValue()).isEqualTo(3);
    }

    @Test
    void headersAndPathsHaveLimits() {
        WebhookSample sample = new WebhookSample(shapeOnly, List.of());
        List<Header> many = new ArrayList<>();
        StringBuilder body = new StringBuilder("{");
        for (int i = 0; i < 600; i++) {
            many.add(new Header("X-Header-" + i, "v"));
            body.append(i == 0 ? "" : ",").append("\"p").append(i).append("\": 1");
        }
        sample.add(many, bytes(body.append("}").toString()), Optional.empty());

        JsonNode json = sample.toJson();

        assertThat(json.get("headers")).hasSize(WebhookSample.MAX_HEADERS);
        assertThat(json.get("paths")).hasSize(WebhookSample.MAX_PATHS);
        assertThat(json.get("note").stringValue())
                .isEqualTo("Paths after the first 500, and below the level 32, are left out.");
    }

    @Test
    void sampleOfNoWebhooksSaysSo() {
        assertThat(new WebhookSample(shapeOnly, List.of()).toJson().toString())
                .isEqualTo(
                        "{\"webhooks\":0,\"eventTypes\":[],\"headers\":[],\"bodies\":"
                                + "{\"json\":0,\"text\":0,\"binary\":0,\"empty\":0},\"paths\":[]}");
    }

    private static byte[] order(double amount, boolean withItems) {
        String items =
                withItems ? "[{\"sku\": \"Zq8Lw2Vx7Rp4Tn1Km6Bs3Hd9Qa\"}, {\"sku\": null}]" : "[]";
        return bytes(
                ("{\"type\": \"orders/create\", \"amount\": %s, \"paid\": %s, \"customer\":"
                                + " {\"name\": \"%s\", \"email\": \"%s\", \"address\": {\"city\":"
                                + " \"Quayside\"}}, \"items\": %s}")
                        .formatted(
                                amount == Math.rint(amount)
                                        ? Long.toString((long) amount)
                                        : Double.toString(amount),
                                withItems,
                                CUSTOMER,
                                EMAIL,
                                items));
    }

    private static List<String> pathsOf(JsonNode sample) {
        List<String> paths = new ArrayList<>();
        sample.get("paths")
                .forEach(path ->
                        paths.add(
                                path.get("path").stringValue()
                                        + " "
                                        + path.get("types").stringValue()
                                        + " "
                                        + path.get("webhooks").intValue()));
        return paths;
    }

    private static JsonNode byPath(JsonNode sample) {
        var paths = JsonMapper.shared().createObjectNode();
        sample.get("paths").forEach(path -> paths.set(path.get("path").stringValue(), path));
        return paths;
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
