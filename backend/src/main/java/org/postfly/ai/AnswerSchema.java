package org.postfly.ai;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON Schema that an answer of a model must fit. The model is given it, as structured output,
 * and Postfly holds the answer to it too, whatever the model was told.
 */
public final class AnswerSchema {

    private static final SchemaRegistry SCHEMAS =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

    private final String json;
    private final Schema schema;

    private AnswerSchema(String json, Schema schema) {
        this.json = json;
        this.schema = schema;
    }

    /**
     * @param json a JSON Schema of an object, as a model takes it for structured output: every
     *     property required, and no other property ({@code additionalProperties: false})
     */
    public static AnswerSchema of(String json) {
        JsonNode node = JsonMapper.shared().readTree(json);
        return new AnswerSchema(
                JsonMapper.shared().writeValueAsString(node), SCHEMAS.getSchema(node));
    }

    /** The schema as the model is given it. */
    String json() {
        return json;
    }

    /** Whether the answer fits the schema. */
    boolean fits(JsonNode answer) {
        return schema.validate(answer).isEmpty();
    }
}
