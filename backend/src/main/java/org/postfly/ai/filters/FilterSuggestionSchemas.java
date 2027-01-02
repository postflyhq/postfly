package org.postfly.ai.filters;

import io.swagger.v3.oas.models.media.Schema;
import java.util.Map;
import org.postfly.openapi.ApiSchema;
import org.postfly.openapi.ApiSchemas;
import org.springframework.stereotype.Component;

/** What the OpenAPI document says about a suggestion of filter rules that no class stands for. */
@Component
class FilterSuggestionSchemas implements ApiSchemas {

    /** What a request for a suggestion names. */
    static final String FILTER_DESCRIPTION = "FilterDescription";

    /** The rules of a connection, which the schemas of the connections declare. */
    static final String FILTER_RULES = "FilterRules";

    @Override
    public Map<String, Schema<?>> schemas() {
        return Map.of(
                FILTER_DESCRIPTION,
                ApiSchema.fields()
                        .required(FilterSuggestionController.SOURCE_ID, ApiSchema.id())
                        .required(FilterSuggestionController.DESCRIPTION, ApiSchema.text())
                        .schema());
    }
}
