package org.postfly.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.postfly.audit.AuditAction;
import org.postfly.audit.AuditLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The limits of the questions to the model, and their notes: the limit of each feature a minute
 * ({@link AiFeatureLimit}), the daily limit, which the database counts for all instances together
 * ({@link AiUsageRepository#reserve}), the metrics ({@link AiMetrics}) and the audit log.
 *
 * <p>A question that went to the model is noted in the audit log as {@code ai.request}, when it is
 * over, by whoever asked it: {@code ok} with an answer, and {@code error} without one. One that a
 * limit held back asked nothing of the model, and is counted in the metrics alone, as a call that
 * the limit of the MCP server refuses is.
 */
final class AiRequests implements AiGuards {

    private static final Logger log = LoggerFactory.getLogger(AiRequests.class);

    private final AiSettings settings;
    private final AiFeatureLimit featureLimit;
    private final AiUsageRepository usage;
    private final AiMetrics metrics;
    private final AuditLog audit;
    private final Clock clock;

    AiRequests(
            AiSettings settings,
            AiFeatureLimit featureLimit,
            AiUsageRepository usage,
            AiMetrics metrics,
            AuditLog audit,
            Clock clock) {
        this.settings = settings;
        this.featureLimit = featureLimit;
        this.usage = usage;
        this.metrics = metrics;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * {@inheritDoc}
     *
     * <p>A feature asks outside any transaction, so that no connection to the database is held
     * while the model thinks, and so that a request that went is counted also when what asked it
     * fails afterwards.
     */
    @Override
    public void admit(AiFeature feature) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A feature asks the model outside any transaction");
        }
        if (!featureLimit.take(feature)) {
            throw new AiException(
                    AiException.Reason.FEATURE_LIMIT, null, featureLimit.untilNext(feature));
        }
    }

    @Override
    public void reserve() {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        if (usage.reserve(today, settings.dailyLimit()).isEmpty()) {
            Instant tomorrow = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            throw new AiException(
                    AiException.Reason.DAILY_LIMIT, null, Duration.between(now, tomorrow));
        }
    }

    @Override
    public void over(AiFeature feature, AiPrompt prompt, AiOutcome outcome) {
        metrics.noted(feature, outcome);
        if (outcome.requests() == 0) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AuditLog.FEATURE, feature.value());
        details.put(AuditLog.PROVIDER, settings.provider().value());
        details.put(AuditLog.MODEL, settings.model());
        details.put(AuditLog.PROMPT, prompt.version());
        details.put(AuditLog.REQUESTS, outcome.requests());
        details.put(
                AuditLog.DURATION_MS, Math.min(Integer.MAX_VALUE, outcome.duration().toMillis()));
        putCount(details, AuditLog.INPUT_TOKENS, outcome.inputTokens());
        putCount(details, AuditLog.OUTPUT_TOKENS, outcome.outputTokens());
        if (outcome.reason() != null) {
            details.put(AuditLog.AI_ERROR, outcome.reason().value());
        }
        Integer status = outcome.status();
        if (status != null && status >= 100 && status <= 599) {
            details.put(AuditLog.STATUS_CODE, status);
        }
        if (outcome.ok()) {
            audit.ok(AuditLog.caller(), AuditAction.AI_REQUEST, null, details);
        } else {
            // In Postfly's words alone: those of the provider can repeat a part of the key.
            log.warn(
                    "A question of the AI feature {} to the model got no answer: {}{}",
                    feature.value(),
                    outcome.result(),
                    status == null ? "" : " (status " + status + ")");
            audit.error(AuditLog.caller(), AuditAction.AI_REQUEST, null, details);
        }
    }

    /** A count that the provider gave, if it is one. */
    private static void putCount(Map<String, Object> details, String name, @Nullable Long count) {
        if (count != null && count >= 0 && count <= Integer.MAX_VALUE) {
            details.put(name, count);
        }
    }
}
