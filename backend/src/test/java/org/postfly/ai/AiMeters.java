package org.postfly.ai;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

/**
 * The metrics of the AI features as Prometheus reads them, for the tests of the guide. They are
 * there only while the features are on, which they are not in the application of the tests, so they
 * are read from a registry of their own: what {@link AiConfig} puts in the registry of the
 * application ({@code AiConfigTests}).
 */
public final class AiMeters {

    private AiMeters() {}

    /** What {@code /actuator/prometheus} answers of the AI features, before they asked. */
    public static String scrape() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        new AiMetrics(registry);
        return registry.scrape();
    }
}
