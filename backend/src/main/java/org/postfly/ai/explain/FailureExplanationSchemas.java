package org.postfly.ai.explain;

import io.swagger.v3.oas.models.media.Schema;
import java.util.Map;
import org.postfly.openapi.ApiSchema;
import org.postfly.openapi.ApiSchemas;
import org.springframework.stereotype.Component;

/** What the OpenAPI document says about an explanation that no class stands for. */
@Component
class FailureExplanationSchemas implements ApiSchemas {

    /** What a request for an explanation names. */
    static final String EXPLANATION_REQUEST = "FailureExplanationRequest";

    /** How sure the model is. */
    static final String CONFIDENCE = "ExplanationConfidence";

    @Override
    public Map<String, Schema<?>> schemas() {
        return Map.of(
                EXPLANATION_REQUEST,
                ApiSchema.fields()
                        .optional(FailureExplanationController.REGENERATE, ApiSchema.truth())
                        .schema(),
                CONFIDENCE,
                ApiSchema.oneOf(FailureExplanations.CONFIDENCES));
    }
}
