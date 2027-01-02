package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.wholeNumber;

import org.postfly.auth.ApiKeyScope;
import org.postfly.common.JsonFields;
import org.postfly.connections.FilterPreview;
import org.postfly.connections.FilterPreviewView;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code test_filter}: holds filter rules against the recent events of a source and saves nothing,
 * as the test of filter rules of the API does.
 */
@Component
class TestFilterTool implements McpTool {

    static final String NAME = "test_filter";

    static final String SOURCE_ID = "sourceId";
    static final String FILTER_RULES = "filterRules";
    static final String SAMPLE_SIZE = "sampleSize";

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Test filter rules",
                    """
                    Holds filter rules against the most recent webhooks of a source, as a \
                    connection with these rules would, and saves nothing. Answers how many of \
                    them match every rule and would be delivered, and the ids of up to 10 that \
                    match and 10 that do not, the most recent first. Call it before \
                    create_connection or update_connection_filters, to see what the rules let \
                    through.\
                    """,
                    ApiKeyScope.READ,
                    Hints.READ_ONLY,
                    object(
                            fields(
                                    SOURCE_ID,
                                    id("The id of the source."),
                                    FILTER_RULES,
                                    ConnectionRows.filterRules(),
                                    SAMPLE_SIZE,
                                    wholeNumber(
                                            "How many of the most recent webhooks to test.",
                                            1,
                                            FilterPreview.MAX_SAMPLE_SIZE,
                                            FilterPreview.DEFAULT_SAMPLE_SIZE)),
                            SOURCE_ID,
                            FILTER_RULES));

    private final FilterPreview preview;

    TestFilterTool(FilterPreview preview) {
        this.preview = preview;
    }

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        FilterPreviewView result = preview.preview(JsonFields.of(given, FilterPreview.FIELDS));
        String summary =
                result.evaluated() == 0
                        ? "The source has no webhooks to test the rules against."
                        : "The rules match %d of the %s."
                                .formatted(
                                        result.matched(),
                                        OverviewTool.count(
                                                result.evaluated(), "most recent webhook"));
        return new Answer(summary, result);
    }
}
