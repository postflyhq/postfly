package org.postfly.ai.redact;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.postfly.common.Header;
import org.postfly.common.RedactedHeaders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class RedactorTests {

    private static final JsonMapper JSON = JsonMapper.shared();

    /** The list of headers as Postfly has it unless it is set. */
    private static final RedactedHeaders BY_DEFAULT =
            RedactedHeaders.parse(
                    "Authorization,Proxy-Authorization,Cookie,Set-Cookie,X-Hub-Signature,"
                            + "X-Hub-Signature-256,Stripe-Signature,Postfly-Signature");

    private static final String ISSUE =
            """
            {"action": "opened",
             "issue": {"number": 4242, "title": "Crash on start", "draft": false,
                       "labels": [{"name": "bug"}, {"name": "p1", "color": null}]},
             "tags": [], "amount": 12.5, "mixed": [1, "one"]}
            """;

    private final Redactor shape = new Redactor(Redaction.shapeOnly(), BY_DEFAULT);

    @Test
    void bodyGoesAsTheTypesAtItsPathsWithoutAValue() {
        JsonNode body = shape.body(bytes(ISSUE));

        assertThat(body.get("format").stringValue()).isEqualTo("json");
        assertThat(body.get("bytes").intValue()).isEqualTo(bytes(ISSUE).length);
        assertThat(shapeOf(body))
                .containsExactly(
                        Map.entry("$", "object"),
                        Map.entry("$.action", "string"),
                        Map.entry("$.issue", "object"),
                        Map.entry("$.issue.number", "number"),
                        Map.entry("$.issue.title", "string"),
                        Map.entry("$.issue.draft", "boolean"),
                        Map.entry("$.issue.labels", "array(2-10)"),
                        Map.entry("$.issue.labels[*]", "object"),
                        Map.entry("$.issue.labels[*].name", "string"),
                        Map.entry("$.issue.labels[*].color", "null"),
                        Map.entry("$.tags", "array(0)"),
                        Map.entry("$.amount", "number"),
                        Map.entry("$.mixed", "array(2-10)"),
                        Map.entry("$.mixed[*]", "number | string"));
        assertThat(body.has("note")).isFalse();
        assertThat(JSON.writeValueAsString(body))
                .doesNotContain("opened")
                .doesNotContain("Crash")
                .doesNotContain("bug")
                .doesNotContain("4242")
                .doesNotContain("12.5")
                .doesNotContain("one");
    }

    /** A name of a property is masked too: a map can have addresses of email as its names. */
    @Test
    void namesOfTheShapeAreMaskedAndQuotedWhereTheyAreNotPlain() {
        JsonNode body =
                shape.body(
                        bytes(
                                """
                                {"ada@example.test": {"x": 1}, "bob@example.test": {"x": "a"},
                                 "a b": 2, "it's": 3, "1st": 4, "%s": 5}
                                """
                                        .formatted("n".repeat(150))));

        assertThat(shapeOf(body))
                .containsOnlyKeys(
                        "$",
                        "$['[email]']",
                        "$['[email]'].x",
                        "$['a b']",
                        "$['it\\'s']",
                        "$['1st']",
                        "$['" + "n".repeat(Redactor.NAME_MAX - 1) + "…']")
                .containsEntry("$['[email]'].x", "number | string");
    }

    @Test
    void listHasHowManyEntriesItHasInARange() {
        assertThat(List.of(0, 1, 2, 10, 11, 100, 101, 1000, 1001, 50_000))
                .extracting(JsonShape::bucket)
                .containsExactly(
                        "0",
                        "1",
                        "2-10",
                        "2-10",
                        "11-100",
                        "11-100",
                        "101-1000",
                        "101-1000",
                        "1001+",
                        "1001+");
    }

    @Test
    void shapeHasTheFirstPathsAndSaysThatTheOthersAreLeftOut() {
        StringBuilder many = new StringBuilder("{");
        for (int i = 0; i < 600; i++) {
            many.append(i == 0 ? "" : ",").append("\"p").append(i).append("\": 1");
        }
        String deep = "[".repeat(40) + "]".repeat(40);

        JsonNode wide = shape.body(bytes(many.append("}").toString()));
        JsonNode deeper = shape.body(bytes(deep));

        assertThat(shapeOf(wide)).hasSize(JsonShape.MAX_PATHS).containsKey("$.p498");
        assertThat(wide.get("note").stringValue())
                .isEqualTo("Paths after the first 500, and below the level 32, are left out.");
        assertThat(shapeOf(deeper)).hasSize(JsonShape.MAX_DEPTH + 1);
        assertThat(deeper.has("note")).isTrue();
    }

    @Test
    void bodyThatIsNoJsonGoesAsWhatItIsAndItsSize() {
        Redactor values = new Redactor(new Redaction(true, List.of()), BY_DEFAULT);
        byte[] form = bytes("email=ada%40example.test&amount=12");
        byte[] trailing = bytes("{\"a\": 1} x");
        byte[] binary = {0, 1, 2, (byte) 0xff};

        assertThat(shape.body(form).toString())
                .isEqualTo("{\"format\":\"text\",\"bytes\":%d}".formatted(form.length));
        assertThat(shape.body(trailing).get("format").stringValue()).isEqualTo("text");
        assertThat(shape.body(binary).toString()).isEqualTo("{\"format\":\"binary\",\"bytes\":4}");
        assertThat(shape.body(new byte[0]).toString())
                .isEqualTo("{\"format\":\"empty\",\"bytes\":0}");
        assertThat(values.body(bytes("Hi ada@example.test")).get("text").stringValue())
                .isEqualTo("Hi [email]");
        assertThat(values.body(binary).has("text")).isFalse();
    }

    @Test
    void valuesGoMaskedAndCut() {
        Redactor values = new Redactor(new Redaction(true, List.of()), BY_DEFAULT);
        String token = "whsec_4eC39HqLyjWDarjtT1zdp7dc";
        String longText = "x".repeat(190) + " " + token + " and more";

        JsonNode body =
                values.body(
                                bytes(
                                        """
                                        {"email": "ada@example.test", "card": 4111111111111111,
                                         "createdMs": 1735689600000, "amount": 12.50, "paid": true,
                                         "note": null, "text": "%s", "list": %s,
                                         "ada@example.test": 1, "bob@example.test": 2}
                                        """
                                                .formatted(longText, numbers(25))))
                        .get("values");

        assertThat(body.get("email").stringValue()).isEqualTo("[email]");
        assertThat(body.get("card").stringValue()).isEqualTo("[card]");
        assertThat(body.get("createdMs").longValue()).isEqualTo(1735689600000L);
        assertThat(body.get("amount").decimalValue()).isEqualByComparingTo("12.50");
        assertThat(body.get("paid").booleanValue()).isTrue();
        assertThat(body.get("note").isNull()).isTrue();
        // Masked first and cut then, so that no start of the key goes.
        assertThat(body.get("text").stringValue())
                .isEqualTo("x".repeat(190) + " [secret]…")
                .hasSize(Redactor.TEXT_MAX);
        assertThat(body.get("list")).hasSize(JsonValues.MAX_LIST + 1);
        assertThat(body.get("list").get(JsonValues.MAX_LIST).stringValue()).isEqualTo("[5 more]");
        assertThat(body.get("[email]").intValue()).isEqualTo(1);
        assertThat(body.get("[email] (2)").intValue()).isEqualTo(2);
        assertThat(JSON.writeValueAsString(body))
                .doesNotContain("example.test")
                .doesNotContain("4eC39");
    }

    @Test
    void valueAtAPathOfTheSettingGoesAsAWholeWord() {
        Redactor values =
                new Redactor(
                        new Redaction(
                                true,
                                RedactPath.parseAll("$.customer, $.items[*].address, $.refs[1]")),
                        BY_DEFAULT);

        JsonNode body =
                values.body(
                                bytes(
                                        """
                                        {"customer": {"name": "Ada", "id": 7},
                                         "items": [{"address": "12 Main St", "sku": "a"},
                                                   {"address": {"street": "Elm"}, "sku": "b"}],
                                         "refs": ["first", "second"]}
                                        """))
                        .get("values");

        assertThat(body.get("customer").stringValue()).isEqualTo("[redacted]");
        assertThat(body.get("items").get(0).get("address").stringValue()).isEqualTo("[redacted]");
        assertThat(body.get("items").get(1).get("address").stringValue()).isEqualTo("[redacted]");
        assertThat(body.get("items").get(1).get("sku").stringValue()).isEqualTo("b");
        assertThat(body.get("refs").get(0).stringValue()).isEqualTo("first");
        assertThat(body.get("refs").get(1).stringValue()).isEqualTo("[redacted]");
        assertThat(JSON.writeValueAsString(body)).doesNotContain("Ada").doesNotContain("Main");
    }

    @Test
    void pathOfTheWholeBodyLeavesOutEveryValue() {
        Redactor values = new Redactor(new Redaction(true, RedactPath.parseAll("$")), BY_DEFAULT);

        assertThat(values.body(bytes(ISSUE)).get("values").stringValue()).isEqualTo("[redacted]");
        assertThat(values.body(bytes("a=1")).get("text").stringValue()).isEqualTo("[redacted]");
    }

    @Test
    void valuesStopAtTheirDepthAndTheirNumber() {
        Redactor values = new Redactor(new Redaction(true, List.of()), BY_DEFAULT);
        StringBuilder wide = new StringBuilder("{");
        for (int i = 0; i < 3_000; i++) {
            wide.append(i == 0 ? "" : ",").append("\"p").append(i).append("\": ").append(i);
        }

        JsonNode deep = values.body(bytes("[".repeat(40) + "]".repeat(40))).get("values");
        JsonNode many = values.body(bytes(wide.append("}").toString())).get("values");

        for (int level = 0; level < JsonValues.MAX_DEPTH; level++) {
            deep = deep.get(0);
        }
        assertThat(deep.stringValue()).isEqualTo("[left out]");
        assertThat(many.get("p1998").intValue()).isEqualTo(1998);
        assertThat(many.has("p1999")).isFalse();
        assertThat(many.get("[left out]").stringValue()).isEqualTo("[1001 more]");
    }

    @Test
    void headersGoByNameWithoutThoseThatCarryASecret() {
        List<Header> headers =
                List.of(
                        new Header("Content-Type", "application/json"),
                        new Header("Authorization", "Bearer s3cret-one"),
                        new Header("Cookie", "session=s3cret-two"),
                        new Header("X-Hub-Signature-256", "sha256=s3cret-three"),
                        new Header("X-Custom-Sig", "s3cret-four"),
                        new Header("Postfly-Ack-Token", "s3cret-five"),
                        new Header("X-Api-Key", "s3cret-six"),
                        new Header("X-Shopify-Hmac-Sha256", "s3cret-seven"),
                        new Header("X-GitHub-Event", "issues"),
                        new Header("x-github-event", "issues"),
                        new Header("From", "ada@example.test"));

        JsonNode names = shape.requestHeaders(headers, List.of("x-custom-sig"));
        JsonNode values =
                new Redactor(new Redaction(true, List.of()), BY_DEFAULT)
                        .requestHeaders(headers, List.of("X-Custom-Sig"));

        assertThat(names.toString()).isEqualTo("[\"Content-Type\",\"X-GitHub-Event\",\"From\"]");
        assertThat(values.toString())
                .isEqualTo(
                        "[{\"name\":\"Content-Type\",\"value\":\"application/json\"},"
                                + "{\"name\":\"X-GitHub-Event\",\"value\":\"issues\"},"
                                + "{\"name\":\"x-github-event\",\"value\":\"issues\"},"
                                + "{\"name\":\"From\",\"value\":\"[email]\"}]");
    }

    /** The list can be set to nothing, and still no header with the word of a secret goes. */
    @Test
    void headersThatCarryASecretNeverGoWhateverTheListSays() {
        Redactor withNoList =
                new Redactor(new Redaction(true, List.of()), RedactedHeaders.parse(""));
        List<Header> headers =
                List.of(
                        new Header("Authorization", "Bearer s3cret-one"),
                        new Header("Proxy-Authorization", "Basic s3cret-two"),
                        new Header("Set-Cookie", "s3cret-three"),
                        new Header("Stripe-Signature", "t=1,v1=s3cret-four"),
                        new Header("Postfly-Signature", "v1=s3cret-five"),
                        new Header("X-Session-Id", "s3cret-six"),
                        new Header("X-Password", "s3cret-seven"),
                        new Header("X-Credentials", "s3cret-eight"),
                        new Header("X-Secret", "s3cret-nine"),
                        new Header("X-Sender-Sig", "s3cret-ten"));

        assertThat(withNoList.requestHeaders(headers, List.of("X-Sender-Sig"))).isEmpty();
        assertThat(withNoList.responseHeaders(headers)).hasSize(1);
    }

    @Test
    void headersOfAnAnswerGoMaskedWithoutThoseThatCarryASecret() {
        JsonNode view =
                shape.responseHeaders(
                        List.of(
                                new Header("Content-Type", "text/plain"),
                                new Header("Set-Cookie", "id=s3cret"),
                                new Header("WWW-Authenticate", "Bearer realm=s3cret"),
                                new Header("X-Request-Id", "550e8400-e29b-41d4-a716-446655440000"),
                                new Header("X-Note", "y".repeat(300))));

        assertThat(view).hasSize(3);
        assertThat(view.get(0).get("value").stringValue()).isEqualTo("text/plain");
        assertThat(view.get(1).get("value").stringValue()).isEqualTo("[secret]");
        assertThat(view.get(2).get("value").stringValue()).hasSize(Redactor.TEXT_MAX).endsWith("…");
    }

    @Test
    void snippetIsMaskedAndCutAtAKilobyteOfWholeCharacters() {
        String jwt =
                "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0";
        byte[] answer = bytes("{\"error\": \"bad token " + jwt + " for ada@example.test\"}");
        // 1,200 bytes of a character of two bytes, and the JWT at the end, where the cut is.
        byte[] long_ = bytes("é".repeat(500) + " " + jwt);
        byte[] broken = {'o', 'k', (byte) 0xc3};

        String cut = shape.snippet(long_);

        assertThat(shape.snippet(answer)).isEqualTo("{\"error\": \"bad token [jwt] for [email]\"}");
        assertThat(cut.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(1024);
        assertThat(cut).isEqualTo("é".repeat(500) + " [jwt]");
        String longer = shape.snippet(bytes("é".repeat(600)));
        assertThat(longer).isEqualTo("é".repeat(510) + "…");
        assertThat(longer.getBytes(StandardCharsets.UTF_8)).hasSize(1023);
        assertThat(shape.snippet(broken)).isEqualTo("ok\uFFFD");
    }

    /** Known secrets in every part that goes: none of them is in what goes, in either mode. */
    @Test
    void noSecretGoesInAnyPartInEitherMode() {
        List<String> secrets =
                List.of(
                        "acme_key_51H8zZ2eZvKYlo2C0aBcDeFgH",
                        "ghp_16C7e42F292c6912E7710c838347Ae178B4a",
                        "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0"
                                + ".dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlF",
                        "a-header-value-with-no-pattern",
                        "ada@example.test");
        byte[] body =
                bytes(
                        """
                        {"apiKey": "%s", "nested": {"token": "%s"}, "jwt": "%s",
                         "email": "%s", "%s": 1}
                        """
                                .formatted(
                                        secrets.get(0),
                                        secrets.get(1),
                                        secrets.get(2),
                                        secrets.get(4),
                                        secrets.get(4)));
        List<Header> headers =
                List.of(
                        new Header("Authorization", "Bearer " + secrets.get(3)),
                        new Header("Postfly-Ack-Token", secrets.get(3)),
                        new Header("X-Signature", secrets.get(3)),
                        new Header("X-Forwarded-Email", secrets.get(4)));
        byte[] answer = bytes("rejected " + String.join(" ", secrets.subList(0, 3)));

        for (boolean includeValues : List.of(false, true)) {
            Redactor redactor = new Redactor(new Redaction(includeValues, List.of()), BY_DEFAULT);
            List<String> sent = new ArrayList<>();
            sent.add(JSON.writeValueAsString(redactor.body(body)));
            sent.add(JSON.writeValueAsString(redactor.requestHeaders(headers, List.of())));
            sent.add(JSON.writeValueAsString(redactor.responseHeaders(headers)));
            sent.add(redactor.snippet(answer));

            for (String secret : secrets) {
                assertThat(String.join("\n", sent)).doesNotContain(secret);
            }
        }
    }

    private static Map<String, String> shapeOf(JsonNode body) {
        Map<String, String> shape = new LinkedHashMap<>();
        body.get("shape")
                .properties()
                .forEach(entry -> shape.put(entry.getKey(), entry.getValue().stringValue()));
        return shape;
    }

    private static String numbers(int count) {
        List<String> numbers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            numbers.add(Integer.toString(i));
        }
        return "[" + String.join(",", numbers) + "]";
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
