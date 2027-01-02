package org.postfly.delivery;

import static org.postfly.openapi.ApiSchema.oneOf;

import io.swagger.v3.oas.models.media.Schema;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.postfly.openapi.ApiSchemas;
import org.springframework.stereotype.Component;

/** What the OpenAPI document says about a diagnosis: its categories and its scopes. */
@Component
class DiagnosisSchemas implements ApiSchemas {

    @Override
    public Map<String, Schema<?>> schemas() {
        return Map.of(
                Diagnosis.CATEGORY_SCHEMA,
                oneOf(Arrays.stream(FailureCategory.values()).map(FailureCategory::value).toList()),
                Diagnosis.SCOPE_SCHEMA,
                oneOf(List.of(Diagnosis.OF_THE_EVENT, Diagnosis.OF_THE_DESTINATION)));
    }
}
