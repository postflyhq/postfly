package org.postfly.destinations;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/**
 * Turns a longest timeout that cannot be used into a short startup message, instead of a stack
 * trace. Registered in {@code META-INF/spring.factories}.
 */
class InvalidTimeoutLimitFailureAnalyzer
        extends AbstractFailureAnalyzer<InvalidTimeoutLimitException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InvalidTimeoutLimitException cause) {
        String action =
                ("Set %s to a number of milliseconds from %d (10 seconds) to %d (an hour), or leave"
                                + " it out for %d (10 minutes).")
                        .formatted(
                                TimeoutLimit.VARIABLE,
                                TimeoutLimit.LEAST_MS,
                                TimeoutLimit.MOST_MS,
                                TimeoutLimit.DEFAULT_MS);
        return new FailureAnalysis(cause.getMessage(), action, cause);
    }
}
