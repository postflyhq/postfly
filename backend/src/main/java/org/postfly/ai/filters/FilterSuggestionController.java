package org.postfly.ai.filters;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Set;
import java.util.UUID;
import org.postfly.ai.AiErrors;
import org.postfly.audit.AuditAction;
import org.postfly.audit.Audited;
import org.postfly.common.InvalidInputException;
import org.postfly.common.JsonFields;
import org.postfly.sources.Source;
import org.postfly.sources.SourceRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Suggests filter rules for a description of the webhooks that a connection is to deliver, and
 * saves nothing. It costs requests to the model, so it takes the scope {@code write}.
 */
@RestController
@RequestMapping("/api/ai/filters")
class FilterSuggestionController {

    static final String SOURCE_ID = "sourceId";
    static final String DESCRIPTION = "description";

    static final Set<String> FIELDS = Set.of(SOURCE_ID, DESCRIPTION);

    /** The longest description, in characters. */
    static final int DESCRIPTION_MAX = 1000;

    static final String NEEDS_A_SOURCE_MESSAGE =
            "A suggestion of filter rules needs a source. Send its id as sourceId.";
    static final String NO_SUCH_SOURCE_MESSAGE = "There is no source with this id.";
    static final String NEEDS_A_DESCRIPTION_MESSAGE =
            "Describe the webhooks that the connection is to deliver, as description.";

    private final SourceRepository sources;
    private final ObjectProvider<FilterSuggestions> suggestions;

    FilterSuggestionController(
            SourceRepository sources, ObjectProvider<FilterSuggestions> suggestions) {
        this.sources = sources;
        this.suggestions = suggestions;
    }

    /**
     * What the request names is checked first, also while the AI features are off, so that a
     * request that cannot be used is told so whatever the settings are.
     */
    @PostMapping("/suggest")
    @Audited(AuditAction.AI_REQUEST)
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(schema = @Schema(ref = FilterSuggestionSchemas.FILTER_DESCRIPTION)))
    FilterSuggestionView suggestFilterRules(@RequestBody JsonNode body) {
        JsonFields fields = JsonFields.of(body, FIELDS);
        String description = description(fields.text(DESCRIPTION));
        Source source = source(fields);
        FilterSuggestions suggesting = suggestions.getIfAvailable();
        if (suggesting == null) {
            throw AiErrors.disabled();
        }
        return suggesting.suggest(source, description);
    }

    private Source source(JsonFields fields) {
        String id = fields.text(SOURCE_ID);
        if (id == null) {
            throw new InvalidInputException(SOURCE_ID, NEEDS_A_SOURCE_MESSAGE);
        }
        UUID sourceId;
        try {
            sourceId = UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException(SOURCE_ID, NO_SUCH_SOURCE_MESSAGE);
        }
        return sources.findById(sourceId)
                .orElseThrow(() -> new InvalidInputException(SOURCE_ID, NO_SUCH_SOURCE_MESSAGE));
    }

    /** The description without the spaces around it. It can have lines. */
    static String description(String text) {
        String stripped = text == null ? "" : text.strip();
        if (stripped.isEmpty()) {
            throw new InvalidInputException(DESCRIPTION, NEEDS_A_DESCRIPTION_MESSAGE);
        }
        if (stripped.codePointCount(0, stripped.length()) > DESCRIPTION_MAX) {
            throw new InvalidInputException(
                    DESCRIPTION,
                    "The description can have up to %d characters.".formatted(DESCRIPTION_MAX));
        }
        if (stripped.codePoints()
                .anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) {
            throw new InvalidInputException(
                    DESCRIPTION,
                    "The description cannot have control characters, but line breaks and tabs.");
        }
        return stripped;
    }
}
