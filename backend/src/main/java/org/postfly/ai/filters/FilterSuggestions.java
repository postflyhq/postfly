package org.postfly.ai.filters;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.postfly.ai.AiAnswer;
import org.postfly.ai.AiClient;
import org.postfly.ai.AiDisclosure;
import org.postfly.ai.AiEnabled;
import org.postfly.ai.AiErrors;
import org.postfly.ai.AiException;
import org.postfly.ai.AiFeature;
import org.postfly.ai.AiPrompt;
import org.postfly.ai.AnswerCheck;
import org.postfly.ai.AnswerSchema;
import org.postfly.ai.SystemPrompt;
import org.postfly.ai.UserContent;
import org.postfly.ai.redact.Redactor;
import org.postfly.ai.redact.WebhookSample;
import org.postfly.common.ApiException;
import org.postfly.connections.FilterPreview;
import org.postfly.connections.FilterPreviewView;
import org.postfly.connections.filter.FilterRules;
import org.postfly.connections.filter.InvalidFilterRulesException;
import org.postfly.events.EventService;
import org.postfly.sources.Source;
import org.postfly.sources.verify.SignatureVerifier;
import org.postfly.sources.verify.VerifierRegistry;
import org.postfly.sources.verify.WebhookRequest;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Asks the model for filter rules that do what a description says, and saves nothing. The model is
 * told the description, the verifier of the source, and what the most recent webhooks of the source
 * were like ({@link WebhookSample}, through the redaction). Its rules are checked as those of a
 * connection: rules that a connection could not have are asked for once more, with what was wrong,
 * and then refused. The rules come with a preview of what they make of the recent events.
 *
 * <p>It is there only while the AI features are on.
 */
@Service
@Conditional(AiEnabled.class)
public class FilterSuggestions {

    static final SystemPrompt SYSTEM = SystemPrompt.load("filter-suggestion.v1");

    /** How many of the most recent webhooks of the source the model is told about. */
    public static final int WEBHOOKS = 50;

    /** The longest explanation and reason that are shown, in characters. */
    static final int WORDS_MAX = 1000;

    static final String RULES = "rules";
    static final String EXPLANATION = "explanation";
    static final String UNSUPPORTED = "unsupported";

    static final String PATH = "path";
    static final String HEADER = "header";
    static final String OP = "op";
    static final String VALUE = "value";

    /** What the model answers: rules as a connection has them, with every field there. */
    static final String SCHEMA_JSON =
            """
            {"type": "object",
             "properties": {
               "rules": {"type": "array", "items": {
                 "type": "object",
                 "properties": {
                   "path": {"anyOf": [{"type": "string"}, {"type": "null"}]},
                   "header": {"anyOf": [{"type": "string"}, {"type": "null"}]},
                   "op": {"type": "string", "enum": %s},
                   "value": {"anyOf": [
                     {"type": "string"}, {"type": "number"}, {"type": "boolean"},
                     {"type": "null"},
                     {"type": "array", "items": {"anyOf": [
                       {"type": "string"}, {"type": "number"}, {"type": "boolean"},
                       {"type": "null"}]}}]}},
                 "required": ["path", "header", "op", "value"],
                 "additionalProperties": false}},
               "explanation": {"type": "string"},
               "unsupported": {"anyOf": [{"type": "string"}, {"type": "null"}]}},
             "required": ["rules", "explanation", "unsupported"],
             "additionalProperties": false}
            """
                    .formatted(
                            FilterRules.operators().stream()
                                    .map(op -> "\"" + op + "\"")
                                    .collect(Collectors.joining(", ", "[", "]")));

    static final AnswerSchema SCHEMA = AnswerSchema.of(SCHEMA_JSON);

    /** The start of the message, before the description. */
    static final String DESCRIBED =
            "The admin describes the webhooks that the connection is to deliver:";

    static final String TOLD_WHY_MESSAGE =
            "The model suggested no filter rules that can be used, also when it was asked once"
                    + " more.";

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final VerifierRegistry verifiers;
    private final EventService events;
    private final Redactor redactor;
    private final AiClient ai;
    private final FilterPreview preview;

    FilterSuggestions(
            VerifierRegistry verifiers,
            EventService events,
            Redactor redactor,
            AiClient ai,
            FilterPreview preview) {
        this.verifiers = verifiers;
        this.events = events;
        this.redactor = redactor;
        this.ai = ai;
        this.preview = preview;
    }

    /**
     * @param description what the connection is to deliver, as it was checked
     * @throws ApiException if the model gave no rules that can be used, or none at all
     */
    public FilterSuggestionView suggest(Source source, String description) {
        Optional<SignatureVerifier> verifier = verifiers.find(source.getVerifier());
        WebhookSample sample =
                new WebhookSample(
                        redactor,
                        verifier.map(found -> found.signatureHeaders(source.getVerifierConfig()))
                                .orElse(List.of()));
        events.eachRecent(
                source.getId(),
                WEBHOOKS,
                event ->
                        sample.add(
                                event.headers(),
                                event.body(),
                                typeOf(
                                        verifier,
                                        new WebhookRequest(event.headers(), event.body()))));
        Question question = new Question(description, source.getVerifier(), sample.toJson());
        AiPrompt prompt = question.prompt(null, null);
        RulesCheck check = new RulesCheck(question, prompt);
        AiAnswer answer;
        try {
            answer = ai.generate(AiFeature.FILTER_SUGGESTION, prompt, SCHEMA, check);
        } catch (AiException e) {
            if (e.reason() == AiException.Reason.INVALID_ANSWER && check.problem != null) {
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        AiErrors.codeOf(e.reason()),
                        TOLD_WHY_MESSAGE + " " + check.problem);
            }
            throw AiErrors.of(e);
        }
        JsonNode value = answer.value();
        String unsupported = unsupportedOf(value);
        ArrayNode rules = unsupported == null ? rulesOf(value) : NODES.arrayNode();
        FilterPreviewView previewed =
                unsupported == null
                        ? preview.preview(
                                source.getId(),
                                FilterPreview.checked(rules),
                                FilterPreview.DEFAULT_SAMPLE_SIZE)
                        : null;
        return new FilterSuggestionView(
                rules,
                cut(value.get(EXPLANATION).stringValue().strip()),
                unsupported,
                previewed,
                answer.model(),
                answer.duration().toMillis(),
                answer.requests(),
                answer.inputTokens(),
                answer.outputTokens(),
                check.sent.stream().map(AiDisclosure::of).toList());
    }

    /**
     * The type of event that the verifier names, if it names one. A verifier is not to throw, and a
     * webhook that it fails at is told about without a type.
     */
    private static Optional<String> typeOf(
            Optional<SignatureVerifier> verifier, WebhookRequest webhook) {
        try {
            return verifier.flatMap(found -> found.eventType(webhook));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Why the model says that the rules cannot do it, or {@code null} if it says nothing. */
    private static @Nullable String unsupportedOf(JsonNode answer) {
        JsonNode reason = answer.get(UNSUPPORTED);
        if (reason == null || !reason.isString() || reason.stringValue().isBlank()) {
            return null;
        }
        return cut(reason.stringValue().strip());
    }

    /**
     * The rules of the answer as a connection has them: a rule names the place that it looks at,
     * and {@code exists} without a value means {@code true}.
     */
    static ArrayNode rulesOf(JsonNode answer) {
        ArrayNode rules = NODES.arrayNode();
        for (JsonNode given : answer.get(RULES)) {
            ObjectNode rule = rules.addObject();
            for (String place : List.of(PATH, HEADER)) {
                JsonNode value = given.get(place);
                if (value != null && !value.isNull()) {
                    rule.set(place, value);
                }
            }
            rule.set(OP, given.get(OP));
            JsonNode value = given.get(VALUE);
            boolean exists = "exists".equals(given.get(OP).stringValue());
            if (value != null && !(exists && value.isNull())) {
                rule.set(VALUE, value);
            }
        }
        return rules;
    }

    /** At most {@value #WORDS_MAX} characters, and never half a character. */
    private static String cut(String text) {
        if (text.length() <= WORDS_MAX) {
            return text;
        }
        int end = WORDS_MAX;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }

    /** What is asked of the model, which a second prompt asks again. */
    private record Question(String description, String verifier, JsonNode webhooks) {

        /**
         * @param answer the answer before, whose rules cannot be used, or {@code null}
         * @param problem what is wrong with its rules, in Postfly's words, or {@code null}
         */
        AiPrompt prompt(@Nullable JsonNode answer, @Nullable String problem) {
            UserContent.Builder message =
                    UserContent.builder()
                            .text(DESCRIBED)
                            .text(description)
                            .text(
                                    "The source checks its webhooks with the verifier \"%s\"."
                                            .formatted(verifier))
                            .text(
                                    "The block \"webhooks\" describes the most recent webhooks of"
                                            + " the source, up to %d.".formatted(WEBHOOKS));
            if (answer != null && problem != null) {
                message.text(
                        "Postfly cannot use the rules of your answer, which is in the block"
                                + " \"previous_answer\": "
                                + problem
                                + " Answer again, with rules that it can use.");
            }
            message.data("webhooks", webhooks);
            if (answer != null) {
                message.data("previous_answer", answer);
            }
            return AiPrompt.of(SYSTEM, message.build());
        }
    }

    /**
     * Holds the rules of an answer to those of a connection, and notes what went: the prompt, and
     * the one that asks again.
     */
    private static final class RulesCheck implements AnswerCheck {

        private final Question question;
        final List<AiPrompt> sent = new ArrayList<>();

        /** What was wrong with the rules of the last answer that had some, or {@code null}. */
        @Nullable String problem;

        RulesCheck(Question question, AiPrompt first) {
            this.question = question;
            sent.add(first);
        }

        @Override
        public Optional<String> problemOf(JsonNode answer) {
            if (unsupportedOf(answer) != null) {
                return Optional.empty();
            }
            try {
                FilterPreview.checked(rulesOf(answer));
                return Optional.empty();
            } catch (InvalidFilterRulesException e) {
                problem = e.getMessage();
                return Optional.of(problem);
            }
        }

        @Override
        public AiPrompt again(AiPrompt asked, JsonNode answer, String problem) {
            AiPrompt again = question.prompt(answer, problem);
            sent.add(again);
            return again;
        }
    }
}
