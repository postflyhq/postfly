package org.postfly.destinations;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.postfly.openapi.DeclaredSchemas;
import tools.jackson.databind.JsonNode;

/**
 * Keeps what the OpenAPI document says about the fields of a destination the same as what {@link
 * DestinationService} reads.
 */
class DestinationSchemasTests {

    private final DeclaredSchemas schemas =
            new DeclaredSchemas(new DestinationSchemas(new TimeoutLimit(TimeoutLimit.DEFAULT_MS)));

    @Test
    void newDestinationAndChangeHaveTheFieldsThatTheServiceReads() {
        assertThat(schemas.fieldsOf(DestinationSchemas.NEW)).isEqualTo(DestinationService.FIELDS);
        assertThat(schemas.fieldsOf(DestinationSchemas.CHANGE))
                .isEqualTo(DestinationService.FIELDS);
    }

    @Test
    void neitherTakesAFieldThatItDoesNotHave() {
        assertThat(schemas.takesNoOtherFields(DestinationSchemas.NEW)).isTrue();
        assertThat(schemas.takesNoOtherFields(DestinationSchemas.CHANGE)).isTrue();
    }

    @Test
    void newDestinationNeedsItsNameAndItsUrlAndAChangeNeedsNothing() {
        assertThat(schemas.requiredOf(DestinationSchemas.NEW)).containsExactly("name", "url");
        assertThat(schemas.requiredOf(DestinationSchemas.CHANGE)).isEmpty();
    }

    @Test
    void newDestinationTakesNullForWhatCanBeLeftOut() {
        assertThat(schemas.takingNull(DestinationSchemas.NEW))
                .containsExactly(
                        "ackTimeoutSeconds",
                        "asyncAck",
                        "headers",
                        "maxConcurrency",
                        "paused",
                        "rateLimitPerMinute",
                        "signingSecret",
                        "timeoutMs");
    }

    @Test
    void changeTakesNullOnlyForWhatADestinationCanBeWithout() {
        assertThat(schemas.takingNull(DestinationSchemas.CHANGE))
                .containsExactly("headers", "rateLimitPerMinute", "signingSecret");
    }

    @Test
    void numbersHaveTheLimitsOfTheService() {
        for (String name : new String[] {DestinationSchemas.NEW, DestinationSchemas.CHANGE}) {
            JsonNode fields = schemas.written(name).get("properties");

            assertThat(fields.get("timeoutMs").get("minimum").intValue())
                    .isEqualTo(DestinationService.TIMEOUT_MS_MIN);
            assertThat(fields.get("timeoutMs").get("maximum").intValue())
                    .isEqualTo(TimeoutLimit.DEFAULT_MS);
            assertThat(fields.get("maxConcurrency").get("minimum").intValue()).isEqualTo(1);
            assertThat(fields.get("maxConcurrency").get("maximum").intValue())
                    .isEqualTo(DestinationService.MAX_CONCURRENCY_MAX);
            JsonNode rateLimit = fields.get("rateLimitPerMinute");
            assertThat(rateLimit.get("minimum").intValue()).isEqualTo(1);
            assertThat(rateLimit.get("maximum").intValue())
                    .isEqualTo(DestinationService.RATE_LIMIT_PER_MINUTE_MAX);
        }
    }

    @Test
    void headerIsSetByTextAndRemovedByNull() {
        JsonNode headers =
                schemas.written(DestinationSchemas.CHANGE).get("properties").get("headers");

        assertThat(headers.toString())
                .isEqualTo(
                        "{\"type\":[\"object\",\"null\"],"
                                + "\"additionalProperties\":{\"type\":[\"string\",\"null\"]}}");
    }

    @Test
    void nothingElseIsDeclared() {
        assertThat(schemas.names()).containsExactly("DestinationChange", "NewDestination");
    }

    @Test
    void longestTimeoutIsTheOneThatTheSettingAllows() {
        DeclaredSchemas shorter =
                new DeclaredSchemas(new DestinationSchemas(new TimeoutLimit(45_000)));

        for (String name : new String[] {DestinationSchemas.NEW, DestinationSchemas.CHANGE}) {
            assertThat(
                            shorter.written(name)
                                    .get("properties")
                                    .get("timeoutMs")
                                    .get("maximum")
                                    .intValue())
                    .isEqualTo(45_000);
        }
    }
}
