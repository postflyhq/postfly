package org.postfly.ai;

import static org.postfly.openapi.ApiSchema.oneOf;

import io.swagger.v3.oas.models.media.Schema;
import java.util.Arrays;
import java.util.Map;
import org.postfly.openapi.ApiSchemas;
import org.springframework.stereotype.Component;

/** What the OpenAPI document says about the AI features that no class stands for. */
@Component
class AiSchemas implements ApiSchemas {

    /** The providers that the AI features can ask. */
    static final String PROVIDER = "AiProvider";

    @Override
    public Map<String, Schema<?>> schemas() {
        return Map.of(
                PROVIDER,
                oneOf(Arrays.stream(AiProvider.values()).map(AiProvider::value).toList()));
    }
}
