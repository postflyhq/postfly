package org.postfly.ai;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The metrics of the AI features, there only while they are on: {@code postfly.ai.requests}, a
 * counter by {@code feature} and by {@code result}, which Prometheus reads as {@code
 * postfly_ai_requests_total}, and {@code postfly.ai.request.duration}, a histogram by {@code
 * feature}, {@code postfly_ai_request_duration_seconds}. They are there for every feature and
 * result from the start, at 0. A label has no name of a model and nothing that was sent.
 */
final class AiMetrics {

    /** The buckets of the histogram, up to the longest timeout and its request tried again. */
    static final List<Duration> BUCKETS =
            List.of(
                    Duration.ofMillis(500),
                    Duration.ofSeconds(1),
                    Duration.ofSeconds(2),
                    Duration.ofSeconds(5),
                    Duration.ofSeconds(10),
                    Duration.ofSeconds(20),
                    Duration.ofSeconds(30),
                    Duration.ofMinutes(1),
                    Duration.ofMinutes(2),
                    Duration.ofMinutes(5),
                    Duration.ofMinutes(10),
                    Duration.ofMinutes(20));

    private final MeterRegistry meters;
    private final Map<AiFeature, Timer> durations = new EnumMap<>(AiFeature.class);

    /** The values of the label {@code result}. */
    static List<String> results() {
        List<String> results = new ArrayList<>();
        results.add(AiOutcome.OK);
        Arrays.stream(AiException.Reason.values())
                .map(AiException.Reason::value)
                .forEach(results::add);
        results.add(AiOutcome.ERROR);
        return List.copyOf(results);
    }

    AiMetrics(MeterRegistry meters) {
        this.meters = meters;
        for (AiFeature feature : AiFeature.values()) {
            for (String result : results()) {
                counter(feature, result);
            }
            durations.put(
                    feature,
                    Timer.builder("postfly.ai.request.duration")
                            .description(
                                    "How long what the AI features asked of the model took, with"
                                            + " the request that was tried again")
                            .tag("feature", feature.value())
                            .serviceLevelObjectives(BUCKETS.toArray(Duration[]::new))
                            .register(meters));
        }
    }

    /** Counts what came of a question, and how long it took if it went to the model. */
    void noted(AiFeature feature, AiOutcome outcome) {
        counter(feature, outcome.result()).increment();
        if (outcome.requests() > 0) {
            durations.get(feature).record(outcome.duration());
        }
    }

    private Counter counter(AiFeature feature, String result) {
        return Counter.builder("postfly.ai.requests")
                .description("What the AI features asked of the model at this instance")
                .tag("feature", feature.value())
                .tag("result", result)
                .register(meters);
    }
}
