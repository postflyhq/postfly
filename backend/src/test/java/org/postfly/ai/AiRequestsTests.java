package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.ApiGuide;
import org.postfly.IntegrationTest;
import org.postfly.TestData;
import org.postfly.ai.AiException.Reason;
import org.postfly.audit.Acting;
import org.postfly.audit.Actor;
import org.postfly.audit.AuditAction;
import org.postfly.audit.AuditEntry;
import org.postfly.audit.AuditEntryRepository;
import org.postfly.audit.AuditLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The limits and the notes of the questions to the model, on the database of the tests: the daily
 * limit for all instances together, the audit log and the metrics.
 */
@IntegrationTest
class AiRequestsTests {

    private static final Instant NOW = Instant.parse("2027-01-01T23:59:30Z");

    private static final LocalDate TODAY = LocalDate.of(2027, 1, 1);

    private static final Actor ADMIN =
            Actor.user(UUID.fromString("0195f000-0000-7000-8000-00000000a001"), "admin@test");

    private static final AiPrompt PROMPT = new AiPrompt("test.v1", "The system.", "The message.");

    @Autowired private AiUsageRepository usage;

    @Autowired private AuditLog audit;

    @Autowired private AuditEntryRepository entries;

    @Autowired private TransactionTemplate transactions;

    @Autowired private TestData data;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void startEmpty() {
        data.deleteEverything();
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void eachRequestTakesAPlaceOfTheDayUntilThereIsNoneLeft() {
        AiRequests requests = requests(3);

        requests.reserve();
        requests.reserve();
        requests.reserve();

        assertThatThrownBy(requests::reserve)
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> {
                            assertThat(e.reason()).isEqualTo(Reason.DAILY_LIMIT);
                            // Until the day of UTC is over.
                            assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(30));
                        });
        assertThat(usage.requestsOn(TODAY)).isEqualTo(3);
    }

    @Test
    void nextDayStartsAgainAndTheDaysBeforeStay() {
        usage.saveAndFlush(new AiUsage(TODAY.minusDays(1), 3));

        requests(3).reserve();

        assertThat(usage.requestsOn(TODAY.minusDays(1))).isEqualTo(3);
        assertThat(usage.requestsOn(TODAY)).isEqualTo(1);
    }

    /** Instances that reserve at the same moment take no more than the limit together. */
    @Test
    void requestsAtTheSameMomentTakeNoMoreThanTheLimit() throws Exception {
        int limit = 25;
        int threads = 40;
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int task = 0; task < threads; task++) {
            tasks.add(() -> {
                start.await();
                return usage.reserve(TODAY, limit).isPresent();
            });
        }

        int reserved = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<Boolean>> results = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                results.add(pool.submit(task));
            }
            start.countDown();
            for (Future<Boolean> result : results) {
                reserved += result.get() ? 1 : 0;
            }
        }

        assertThat(reserved).isEqualTo(limit);
        assertThat(usage.requestsOn(TODAY)).isEqualTo(limit);
    }

    /** A feature asks outside any transaction: no connection is held while the model thinks. */
    @Test
    void featureMayNotAskInsideATransaction() {
        AiRequests requests = requests(3);

        assertThatThrownBy(() ->
                        transactions.executeWithoutResult(status -> requests.admit(AiFeature.TEST)))
                .isInstanceOf(IllegalStateException.class);
        requests.admit(AiFeature.TEST);
    }

    @Test
    void featureThatAskedTooOftenIsToldWhenToAskAgain() {
        AiRequests requests = requests(500);
        for (int request = 1; request <= AiFeatureLimit.REQUESTS_A_MINUTE; request++) {
            requests.admit(AiFeature.TEST);
        }

        assertThatThrownBy(() -> requests.admit(AiFeature.TEST))
                .isInstanceOfSatisfying(
                        AiException.class,
                        e -> {
                            assertThat(e.reason()).isEqualTo(Reason.FEATURE_LIMIT);
                            assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(3));
                        });
        assertThat(usage.requestsOn(TODAY)).isZero();
    }

    @Test
    void answerIsNotedWithItsModelAndItsCostsAndNothingThatWasSent() {
        signIn();

        requests(500)
                .over(
                        AiFeature.TEST,
                        PROMPT,
                        new AiOutcome(null, false, null, Duration.ofMillis(1_234), 2, 24L, 10L));

        AuditEntry entry = onlyEntry();
        assertThat(entry.getAction()).isEqualTo("ai.request");
        assertThat(entry.getResult()).isEqualTo("ok");
        assertThat(entry.getActorType()).isEqualTo("user");
        assertThat(entry.getActorId()).isEqualTo(ADMIN.id());
        assertThat(entry.getTargetType()).isNull();
        assertThat(entry.getTargetId()).isNull();
        assertThat(entry.getDetails())
                .isEqualTo(
                        JsonMapper.shared()
                                .readTree(
                                        """
                                        {"feature": "test", "provider": "openai",
                                         "model": "gpt-test", "prompt": "test.v1",
                                         "requests": 2, "durationMs": 1234,
                                         "inputTokens": 24, "outputTokens": 10}
                                        """));
        assertThat(entry.getDetails().toString())
                .doesNotContain(PROMPT.system())
                .doesNotContain(PROMPT.user());
        assertThat(count("ok")).isEqualTo(1);
        assertThat(meters.get("postfly.ai.request.duration").tag("feature", "test").timer().count())
                .isEqualTo(1);
    }

    @Test
    void questionWithoutAnAnswerIsAnErrorWithWhatCameOfIt() {
        requests(500)
                .over(
                        AiFeature.TEST,
                        PROMPT,
                        AiOutcome.failed(
                                new AiException(Reason.REFUSED, 401, null),
                                Duration.ofMillis(80),
                                1,
                                null,
                                null));

        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("error");
        // Postfly itself, where there is no request.
        assertThat(entry.getActorType()).isEqualTo("system");
        assertThat(entry.getDetails().get("aiError").stringValue()).isEqualTo("refused");
        assertThat(entry.getDetails().get("statusCode").intValue()).isEqualTo(401);
        assertThat(entry.getDetails().has("inputTokens")).isFalse();
        assertThat(count("refused")).isEqualTo(1);
    }

    @Test
    void faultIsAnErrorWithoutAReason() {
        requests(500)
                .over(
                        AiFeature.TEST,
                        PROMPT,
                        AiOutcome.faulted(Duration.ofMillis(80), 1, null, null));

        AuditEntry entry = onlyEntry();
        assertThat(entry.getResult()).isEqualTo("error");
        assertThat(entry.getDetails().has("aiError")).isFalse();
        assertThat(count("error")).isEqualTo(1);
    }

    /** What a limit held back asked nothing of the model, and is counted alone. */
    @Test
    void questionThatALimitHeldBackIsCountedAndNotNoted() {
        AiRequests requests = requests(500);

        for (Reason reason : List.of(Reason.FEATURE_LIMIT, Reason.DAILY_LIMIT)) {
            requests.over(
                    AiFeature.TEST,
                    PROMPT,
                    AiOutcome.failed(new AiException(reason), Duration.ofMillis(3), 0, null, null));
        }

        assertThat(entries.count()).isZero();
        assertThat(count("feature_limit")).isEqualTo(1);
        assertThat(count("daily_limit")).isEqualTo(1);
        assertThat(meters.get("postfly.ai.request.duration").tag("feature", "test").timer().count())
                .isZero();
    }

    /** A count that the provider gave and that cannot be one is left out, not noted wrong. */
    @Test
    void countsThatCannotBeOnesAreLeftOut() {
        requests(500)
                .over(
                        AiFeature.TEST,
                        PROMPT,
                        new AiOutcome(
                                Reason.REFUSED,
                                false,
                                999,
                                Duration.ofMillis(3),
                                1,
                                -1L,
                                1L << 40));

        assertThat(onlyEntry().getDetails().propertyNames())
                .doesNotContain("statusCode", "inputTokens", "outputTokens");
    }

    /**
     * The details are the ones of the row of {@code ai.request} in the guide to the API, and the
     * reasons of a question that went are the ones that it lists.
     */
    @Test
    void detailsAreTheOnesThatTheGuideHas() {
        assumeTrue(ApiGuide.read().isPresent(), "docs/api.md is not next to the backend folder");
        ApiGuide guide = ApiGuide.read().orElseThrow();
        AiRequests requests = requests(500);
        Duration took = Duration.ofMillis(80);

        requests.over(AiFeature.TEST, PROMPT, new AiOutcome(null, false, null, took, 1, 12L, 5L));
        requests.over(
                AiFeature.TEST,
                PROMPT,
                AiOutcome.failed(new AiException(Reason.REFUSED, 401, null), took, 1, 12L, 5L));

        Set<String> names = new TreeSet<>();
        entries.findAll().forEach(entry -> names.addAll(entry.getDetails().propertyNames()));
        assertThat(names)
                .isEqualTo(
                        ApiGuide.literals(
                                guide.meanings("### Actions").get(AuditAction.AI_REQUEST.value())));
        String actions = guide.section("### Actions").replaceAll("\\s+", " ");
        int from = actions.indexOf("Its `aiError` is");
        assertThat(from).isNotNegative();
        Set<String> reasons =
                new TreeSet<>(
                        ApiGuide.literals(actions.substring(from, actions.indexOf('.', from))));
        assertThat(reasons.remove("aiError")).isTrue();
        assertThat(reasons)
                .containsExactlyInAnyOrderElementsOf(
                        Arrays.stream(Reason.values())
                                // A question that its limit held back did not go.
                                .filter(reason -> reason != Reason.FEATURE_LIMIT)
                                .map(Reason::value)
                                .toList());
    }

    @Test
    void everyFeatureAndResultIsThereFromTheStart() {
        requests(500);

        Map<String, List<String>> results = new TreeMap<>();
        meters.get("postfly.ai.requests")
                .counters()
                .forEach(counter -> {
                    assertThat(counter.count()).isZero();
                    results.computeIfAbsent(
                                    counter.getId().getTag("feature"), f -> new ArrayList<>())
                            .add(counter.getId().getTag("result"));
                });
        assertThat(results).containsOnlyKeys("test", "filter_suggestion", "failure_explanation");
        assertThat(results.get("filter_suggestion"))
                .containsExactlyInAnyOrderElementsOf(results.get("test"));
        assertThat(results.get("failure_explanation"))
                .containsExactlyInAnyOrderElementsOf(results.get("test"));
        assertThat(results.get("test"))
                .containsExactlyInAnyOrder(
                        "ok",
                        "unreachable",
                        "timeout",
                        "refused",
                        "rate_limited",
                        "invalid_answer",
                        "daily_limit",
                        "feature_limit",
                        "error")
                .containsExactlyInAnyOrderElementsOf(AiMetrics.results());
    }

    private AiRequests requests(int dailyLimit) {
        Map<String, @Nullable String> set = new HashMap<>();
        set.put(AiSettings.ENABLED, "true");
        set.put(AiSettings.PROVIDER, "openai");
        set.put(AiSettings.BASE_URL, "http://127.0.0.1:9/v1");
        set.put(AiSettings.MODEL, "gpt-test");
        set.put(AiSettings.DAILY_REQUEST_LIMIT, Integer.toString(dailyLimit));
        AiSettings settings = AiSettings.parse(set);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        return new AiRequests(
                settings, new AiFeatureLimit(clock), usage, new AiMetrics(meters), audit, clock);
    }

    private AuditEntry onlyEntry() {
        List<AuditEntry> all = entries.findAll();
        assertThat(all).hasSize(1);
        return all.getFirst();
    }

    private double count(String result) {
        return meters.get("postfly.ai.requests")
                .tag("feature", "test")
                .tag("result", result)
                .counter()
                .count();
    }

    private static void signIn() {
        Acting admin = () -> ADMIN;
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken(admin, null, "ROLE_ADMIN"));
    }
}
