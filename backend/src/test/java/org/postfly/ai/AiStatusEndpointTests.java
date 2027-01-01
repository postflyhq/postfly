package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.postfly.ApiAnswers.bodyOf;

import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.ApiAnswers;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.postfly.audit.AuditEntryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/** What the API says of the AI features, which are off in the application of the tests. */
@IntegrationTest
class AiStatusEndpointTests {

    @Autowired private MockMvcTester mvc;

    @Autowired private TestData data;

    @Autowired private AiUsageRepository usage;

    @Autowired private AuditEntryRepository entries;

    @Autowired private Clock clock;

    private Cookie session;

    @BeforeEach
    void setUpTheInstance() {
        data.deleteEverything();
        session = TestAdmin.setUp(mvc);
    }

    @AfterEach
    void cleanUp() {
        data.deleteEverything();
    }

    @Test
    void featuresThatAreOffShowNothingButTheCountOfToday() {
        usage.saveAndFlush(new AiUsage(LocalDate.now(clock.withZone(ZoneOffset.UTC)), 7));
        usage.saveAndFlush(
                new AiUsage(LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(1), 9));

        MvcTestResult result =
                TestAdmin.signedIn(mvc.get().uri("/api/ai/status"), session).exchange();

        assertThat(result).hasStatusOk();
        JsonNode status = bodyOf(result);
        List<String> fields = new ArrayList<>();
        status.propertyNames().forEach(fields::add);
        assertThat(fields)
                .containsExactly(
                        "enabled",
                        "provider",
                        "model",
                        "baseUrlHost",
                        "requestsToday",
                        "dailyLimit",
                        "includeValues",
                        "redactPaths");
        assertThat(status.get("enabled").booleanValue()).isFalse();
        assertThat(status.get("provider").isNull()).isTrue();
        assertThat(status.get("model").isNull()).isTrue();
        assertThat(status.get("baseUrlHost").isNull()).isTrue();
        assertThat(status.get("requestsToday").intValue()).isEqualTo(7);
        assertThat(status.get("dailyLimit").isNull()).isTrue();
        assertThat(status.get("includeValues").isNull()).isTrue();
        assertThat(status.get("redactPaths").isNull()).isTrue();
    }

    @Test
    void featuresThatAreOnShowTheirSettingsButTheKeyAndThePath() {
        AiSettings settings =
                AiSettings.parse(
                        Map.of(
                                AiSettings.ENABLED, "true",
                                AiSettings.PROVIDER, "anthropic",
                                AiSettings.BASE_URL, "https://models.test:8443/account-4Kp8",
                                AiSettings.MODEL, "claude-a",
                                AiSettings.DAILY_REQUEST_LIMIT, "40",
                                AiSettings.INCLUDE_VALUES, "true",
                                AiSettings.REDACT_PATHS, "$.customer.email, $.items[*].address"));
        AiStatusController controller = new AiStatusController(settings, usage, clock);

        assertThat(controller.getAiStatus())
                .isEqualTo(
                        new AiStatusView(
                                true,
                                "anthropic",
                                "claude-a",
                                "models.test:8443",
                                0,
                                40,
                                true,
                                List.of("$.customer.email", "$.items[*].address")));
    }

    /** Today is the day of UTC, whatever the time zone of the clock of the instance is. */
    @Test
    void todayIsTheDayOfUtc() {
        Instant justAfterMidnight = Instant.parse("2027-01-02T00:05:00Z");
        usage.saveAndFlush(new AiUsage(LocalDate.parse("2027-01-01"), 3));
        usage.saveAndFlush(new AiUsage(LocalDate.parse("2027-01-02"), 4));
        AiStatusController inTokyo =
                new AiStatusController(
                        AiSettings.off(),
                        usage,
                        Clock.fixed(justAfterMidnight, ZoneId.of("Asia/Tokyo")));
        AiStatusController inOhio =
                new AiStatusController(
                        AiSettings.off(),
                        usage,
                        Clock.fixed(justAfterMidnight, ZoneId.of("America/New_York")));

        assertThat(inTokyo.getAiStatus().requestsToday()).isEqualTo(4);
        assertThat(inOhio.getAiStatus().requestsToday()).isEqualTo(4);
    }

    /** While the features are off, a test asks nothing and counts nothing. */
    @Test
    void testWhileTheFeaturesAreOffAsksNothing() {
        MvcTestResult result =
                TestAdmin.signedIn(mvc.post().uri("/api/ai/test"), session).exchange();

        ApiAnswers.assertError(
                result,
                HttpStatus.CONFLICT,
                "ai_disabled",
                "The AI features are off. POSTFLY_AI_ENABLED turns them on.");
        assertThat(usage.count()).isZero();
        assertThat(entries.findAll()).noneMatch(entry -> entry.getAction().equals("ai.request"));
    }
}
