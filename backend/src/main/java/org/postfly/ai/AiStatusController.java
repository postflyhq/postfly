package org.postfly.ai;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.postfly.ai.redact.RedactPath;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Whether the AI features are on, for the page of the AI settings. It answers while they are off
 * too, and asks no model.
 */
@RestController
@RequestMapping("/api/ai")
class AiStatusController {

    private final AiSettings settings;

    private final AiUsageRepository usage;

    private final Clock clock;

    AiStatusController(AiSettings settings, AiUsageRepository usage, Clock clock) {
        this.settings = settings;
        this.usage = usage;
        this.clock = clock;
    }

    @GetMapping("/status")
    AiStatusView getAiStatus() {
        int today = usage.requestsOn(LocalDate.now(clock.withZone(ZoneOffset.UTC)));
        if (!settings.enabled()) {
            return new AiStatusView(false, null, null, null, today, null, null, null);
        }
        return new AiStatusView(
                true,
                settings.provider().value(),
                settings.model(),
                settings.baseUrlHost(),
                today,
                settings.dailyLimit(),
                settings.redaction().includeValues(),
                settings.redaction().paths().stream().map(RedactPath::text).toList());
    }
}
