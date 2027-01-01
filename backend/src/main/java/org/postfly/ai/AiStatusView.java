package org.postfly.ai;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Whether the AI features are on, and with what, as the API shows it. The settings are those of the
 * instance that answers. The key of the provider is never a part of it.
 *
 * @param enabled whether the AI features are on, as {@code POSTFLY_AI_ENABLED} says
 * @param provider whom they ask, or {@code null} while they are off
 * @param model the name of the model, or {@code null} while they are off
 * @param baseUrlHost the host of the address that the requests go to, with its port if the address
 *     names one, or {@code null} while they are off. The rest of the address is not shown.
 * @param requestsToday how many requests went to the model today, in UTC, from all instances
 * @param dailyLimit how many may go on a day, or {@code null} while they are off
 * @param includeValues whether the values of webhooks go to the model, masked, and not their shape
 *     alone, or {@code null} while they are off
 * @param redactPaths the places in the JSON of a body whose values never go, as {@code
 *     POSTFLY_AI_REDACT_PATHS} names them, or {@code null} while they are off
 */
record AiStatusView(
        boolean enabled,
        @Schema(ref = AiSchemas.PROVIDER) @Nullable String provider,
        @Nullable String model,
        @Nullable String baseUrlHost,
        int requestsToday,
        @Nullable Integer dailyLimit,
        @Nullable Boolean includeValues,
        @Nullable List<String> redactPaths) {}
