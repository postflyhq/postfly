package org.postfly.retention;

import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The settings of how long events and the entries of the audit log are kept, which every instance
 * checks when it starts, and the job that deletes older ones, which the instances that send
 * deliveries run.
 */
@Configuration(proxyBeanMethods = false)
class RetentionConfig {

    @Bean
    RetentionSettings retentionSettings(
            @Value("${postfly.retention.days:90}") int days,
            @Value("${postfly.retention.audit-days:90}") int auditDays,
            @Value("${postfly.retention.time:03:00}") String time) {
        return RetentionSettings.of(days, auditDays, time);
    }

    /**
     * Started with the application on an instance that sends deliveries, as the delivery worker is.
     * An instance that only receives events does nothing in the background.
     */
    @Bean
    @ConditionalOnProperty(name = "postfly.worker.enabled", matchIfMissing = true)
    RetentionJob retentionJob(
            Retention retention,
            RetentionSettings settings,
            Clock clock,
            @Value("${spring.lifecycle.timeout-per-shutdown-phase:30s}") Duration shutdownWait) {
        return new RetentionJob(retention, settings, clock, shutdownWait);
    }
}
