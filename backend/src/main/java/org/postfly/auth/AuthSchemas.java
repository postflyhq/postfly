package org.postfly.auth;

import static org.postfly.openapi.ApiSchema.fields;
import static org.postfly.openapi.ApiSchema.listOf;
import static org.postfly.openapi.ApiSchema.named;
import static org.postfly.openapi.ApiSchema.oneOf;
import static org.postfly.openapi.ApiSchema.text;

import io.swagger.v3.oas.models.media.Schema;
import java.util.Map;
import org.postfly.openapi.ApiSchemas;
import org.springframework.stereotype.Component;

/**
 * What the OpenAPI document says about the API keys that no class stands for: the scopes, and the
 * fields of a new key, which {@link ApiKeys} reads one by one.
 */
@Component
class AuthSchemas implements ApiSchemas {

    /** What an API key may do. */
    static final String SCOPE = "ApiKeyScope";

    /** What a request for a new key can name. */
    static final String NEW_KEY = "NewKey";

    @Override
    public Map<String, Schema<?>> schemas() {
        Schema<?> scopes = listOf(named(SCOPE));
        scopes.setMinItems(1);
        scopes.setDefault(ApiKeys.DEFAULT_SCOPES.stream().map(ApiKeyScope::value).toList());
        return Map.of(
                SCOPE,
                oneOf(ApiKeyScope.ALL.stream().map(ApiKeyScope::value).toList()),
                NEW_KEY,
                fields().required(ApiKeys.NAME, text()).optional(ApiKeys.SCOPES, scopes).schema());
    }
}
