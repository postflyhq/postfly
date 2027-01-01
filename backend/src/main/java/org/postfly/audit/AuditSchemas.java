package org.postfly.audit;

import static org.postfly.openapi.ApiSchema.id;
import static org.postfly.openapi.ApiSchema.listOf;
import static org.postfly.openapi.ApiSchema.oneOf;
import static org.postfly.openapi.ApiSchema.text;
import static org.postfly.openapi.ApiSchema.truth;
import static org.postfly.openapi.ApiSchema.wholeNumber;

import io.swagger.v3.oas.models.media.Schema;
import java.util.Arrays;
import java.util.Map;
import org.postfly.openapi.ApiSchema;
import org.postfly.openapi.ApiSchemas;
import org.springframework.stereotype.Component;

/** What the OpenAPI document says about the entries of the audit log. */
@Component
class AuditSchemas implements ApiSchemas {

    static final String ACTOR_TYPE = "AuditActorType";

    static final String ACTION = "AuditAction";

    /** What kind of thing an entry is about. */
    static final String TARGET_TYPE = "AuditTargetType";

    static final String RESULT = "AuditResult";

    static final String DETAILS = "AuditDetails";

    @Override
    public Map<String, Schema<?>> schemas() {
        return Map.of(
                ACTOR_TYPE,
                oneOf(Arrays.stream(ActorType.values()).map(ActorType::value).toList()),
                ACTION,
                oneOf(Arrays.stream(AuditAction.values()).map(AuditAction::value).toList()),
                TARGET_TYPE,
                oneOf(Arrays.stream(TargetType.values()).map(TargetType::value).toList()),
                RESULT,
                oneOf(Arrays.stream(AuditResult.values()).map(AuditResult::value).toList()),
                DETAILS,
                details());
    }

    /** Every name that an entry can have in its details, each of them only where it says so. */
    private static Schema<?> details() {
        return ApiSchema.fields()
                .optional(AuditedRequests.OPERATION, text())
                .optional(AuditLog.SCOPE, text())
                .optional(AuditLog.SCOPES, listOf(text()))
                .optional(AuditLog.FIELDS, listOf(text()))
                .optional(AuditLog.COUNT, wholeNumber(0, Integer.MAX_VALUE))
                .optional(AuditLog.EVENT_ID, id())
                .optional(AuditLog.RETRY_ID, id())
                .optional(AuditLog.SOURCE_ID, id())
                .optional(AuditLog.DESTINATION_ID, id())
                .optional(AuditLog.SUCCEEDED, truth())
                .optional(AuditLog.STATUS_CODE, wholeNumber(100, 599))
                .optional(AuditLog.TOOL, text())
                .optional(AuditLog.ARGUMENTS, listOf(text()))
                .optional(AuditLog.DURATION_MS, wholeNumber(0, Integer.MAX_VALUE))
                .optional(AuditLog.TOOL_ERROR, text())
                .optional(AuditLog.FEATURE, text())
                .optional(AuditLog.PROVIDER, text())
                .optional(AuditLog.MODEL, text())
                .optional(AuditLog.PROMPT, text())
                .optional(AuditLog.REQUESTS, wholeNumber(1, Integer.MAX_VALUE))
                .optional(AuditLog.INPUT_TOKENS, wholeNumber(0, Integer.MAX_VALUE))
                .optional(AuditLog.OUTPUT_TOKENS, wholeNumber(0, Integer.MAX_VALUE))
                .optional(AuditLog.AI_ERROR, text())
                .schema();
    }
}
