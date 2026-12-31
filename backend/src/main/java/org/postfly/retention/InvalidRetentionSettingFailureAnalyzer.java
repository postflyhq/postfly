package org.postfly.retention;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/**
 * Turns a retention setting that cannot be used into a short startup message, instead of a stack
 * trace. Registered in {@code META-INF/spring.factories}.
 */
class InvalidRetentionSettingFailureAnalyzer
        extends AbstractFailureAnalyzer<InvalidRetentionSettingException> {

    @Override
    protected FailureAnalysis analyze(
            Throwable rootFailure, InvalidRetentionSettingException cause) {
        String action =
                switch (cause.variable()) {
                    case RetentionSettings.TIME ->
                            "Set %s to a time such as 03:00, or leave it out to use the default.";
                    case RetentionSettings.AUDIT_DAYS -> days("the entries");
                    default -> days("events");
                };
        return new FailureAnalysis(cause.getMessage(), action.formatted(cause.variable()), cause);
    }

    private static String days(String what) {
        return "Set %s to 1 or more, or leave it out to use the default. To keep "
                + what
                + " for long, set a large number, such as 3650 for ten years.";
    }
}
