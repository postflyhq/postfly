package org.postfly.destinations;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The settings of the destinations, which every instance checks when it starts. */
@Configuration(proxyBeanMethods = false)
class DestinationsConfig {

    @Bean
    TimeoutLimit timeoutLimit(
            @Value("${postfly.delivery.max-timeout-ms:" + TimeoutLimit.DEFAULT_MS + "}")
                    long maxMs) {
        return TimeoutLimit.of(maxMs);
    }
}
