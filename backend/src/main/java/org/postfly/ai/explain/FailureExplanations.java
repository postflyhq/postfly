package org.postfly.ai.explain;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.postfly.ai.AiAnswer;
import org.postfly.ai.AiClient;
import org.postfly.ai.AiDisclosure;
import org.postfly.ai.AiEnabled;
import org.postfly.ai.AiErrors;
import org.postfly.ai.AiException;
import org.postfly.ai.AiFeature;
import org.postfly.ai.AiPrompt;
import org.postfly.ai.AnswerSchema;
import org.postfly.ai.SystemPrompt;
import org.postfly.ai.UserContent;
import org.postfly.ai.redact.Redactor;
import org.postfly.delivery.DeliveryAttempt;
import org.postfly.delivery.DeliveryAttemptRepository;
import org.postfly.delivery.DeliveryRepository;
import org.postfly.delivery.Diagnosis;
import org.postfly.delivery.DiagnosisService;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationService;
import org.postfly.events.EventBody;
import org.postfly.events.EventDeliveries.DeliveryView;
import org.postfly.events.EventService;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Asks the model why a delivery fails, beside the diagnosis of Postfly, and keeps its answer for
 * the number of attempts that the delivery has. The model is told the diagnosis, the latest
 * attempts with what the destination answered (through the redaction), the host of the destination
 * and its settings, how the deliveries to it went lately, and what the body of the webhook is like.
 * It is never told the URL of the destination, its headers or its signing secret.
 *
 * <p>It is there only while the AI features are on.
 */
@Service
@Conditional(AiEnabled.class)
public class FailureExplanations {

    static final SystemPrompt SYSTEM = SystemPrompt.load("failure-explanation.v1");

    /** How many of the latest attempts of the delivery the model is told about. */
    public static final int ATTEMPTS = 10;

    /** The longest text of the answer that is shown, in characters. */
    static final int WORDS_MAX = 1000;

    /** The most fixes that are shown. */
    static final int FIXES_MAX = 5;

    static final List<String> CONFIDENCES = List.of("low", "medium", "high");

    static final String SUMMARY = "summary";
    static final String LIKELY_CAUSE = "likelyCause";
    static final String SUGGESTED_FIXES = "suggestedFixes";
    static final String CONFIDENCE = "confidence";

    /** What the model answers. */
    static final String SCHEMA_JSON =
            """
            {"type": "object",
             "properties": {
               "summary": {"type": "string"},
               "likelyCause": {"type": "string"},
               "suggestedFixes": {"type": "array", "items": {"type": "string"}},
               "confidence": {"type": "string", "enum": ["low", "medium", "high"]}},
             "required": ["summary", "likelyCause", "suggestedFixes", "confidence"],
             "additionalProperties": false}
            """;

    static final AnswerSchema SCHEMA = AnswerSchema.of(SCHEMA_JSON);

    /** The start of the message. */
    static final String ASKED =
            "Postfly could not deliver a webhook to a destination, and the admin asks you why.";

    /**
     * An address in words of an error, which can have a token in its path or its query. A mark
     * after it, such as the comma or the full stop of a sentence, is no part of it.
     */
    private static final Pattern ADDRESS =
            Pattern.compile("(?i)\\bhttps?://[^\\s\"'<>]*[^\\s\"'<>.,;:!?)\\]]");

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final DiagnosisService diagnoses;
    private final DeliveryRepository deliveries;
    private final DeliveryAttemptRepository attempts;
    private final DestinationService destinations;
    private final EventService events;
    private final Redactor redactor;
    private final AiClient ai;
    private final DeliveryExplanationRepository explanations;

    FailureExplanations(
            DiagnosisService diagnoses,
            DeliveryRepository deliveries,
            DeliveryAttemptRepository attempts,
            DestinationService destinations,
            EventService events,
            Redactor redactor,
            AiClient ai,
            DeliveryExplanationRepository explanations) {
        this.diagnoses = diagnoses;
        this.deliveries = deliveries;
        this.attempts = attempts;
        this.destinations = destinations;
        this.events = events;
        this.redactor = redactor;
        this.ai = ai;
        this.explanations = explanations;
    }

    /**
     * The explanation of a delivery whose latest attempt failed: the one that was kept for its
     * number of attempts, or a new one.
     *
     * @param diagnosis the diagnosis of the delivery
     * @param regenerate whether to ask the model again, also when an explanation was kept
     * @throws org.postfly.common.ApiException if the model gave no answer that can be used
     */
    public FailureExplanationView explain(
            DeliveryView delivery, Diagnosis diagnosis, boolean regenerate) {
        if (!regenerate) {
            Optional<DeliveryExplanation> kept =
                    explanations
                            .findById(delivery.id())
                            .filter(found -> found.getAttemptCount() == delivery.attemptCount());
            if (kept.isPresent()) {
                return viewOf(kept.get(), true);
            }
        }
        AiPrompt prompt = promptFor(delivery, diagnosis);
        AiAnswer answer;
        try {
            answer = ai.generate(AiFeature.FAILURE_EXPLANATION, prompt, SCHEMA);
        } catch (AiException e) {
            throw AiErrors.of(e);
        }
        ObjectNode explained = shown(answer.value());
        JsonNode sent = JSON.valueToTree(List.of(AiDisclosure.of(prompt)));
        // A delivery that is gone meanwhile keeps nothing, and is still answered.
        Instant createdAt =
                explanations
                        .keep(
                                delivery.id(),
                                delivery.attemptCount(),
                                explained.toString(),
                                sent.toString(),
                                answer.model(),
                                answer.duration().toMillis(),
                                answer.requests(),
                                answer.inputTokens(),
                                answer.outputTokens())
                        .orElseGet(Instant::now);
        return viewOf(
                new DeliveryExplanation(
                        delivery.id(),
                        delivery.attemptCount(),
                        explained,
                        sent,
                        answer.model(),
                        answer.duration().toMillis(),
                        answer.requests(),
                        answer.inputTokens(),
                        answer.outputTokens(),
                        createdAt),
                false);
    }

    private static FailureExplanationView viewOf(DeliveryExplanation kept, boolean cached) {
        JsonNode answer = kept.getAnswer();
        List<String> fixes = new ArrayList<>();
        answer.get(SUGGESTED_FIXES).forEach(fix -> fixes.add(fix.stringValue()));
        List<AiDisclosure> sent = new ArrayList<>();
        kept.getSent().forEach(prompt -> sent.add(JSON.treeToValue(prompt, AiDisclosure.class)));
        return new FailureExplanationView(
                kept.getDeliveryId(),
                kept.getAttemptCount(),
                answer.get(SUMMARY).stringValue(),
                answer.get(LIKELY_CAUSE).stringValue(),
                fixes,
                answer.get(CONFIDENCE).stringValue(),
                cached,
                kept.getCreatedAt(),
                kept.getModel(),
                kept.getDurationMs(),
                kept.getRequests(),
                kept.getInputTokens(),
                kept.getOutputTokens(),
                sent);
    }

    /**
     * The answer as it is shown and kept: its texts without the spaces around them and at most
     * {@value #WORDS_MAX} characters each, and the first {@value #FIXES_MAX} fixes that say
     * something.
     */
    static ObjectNode shown(JsonNode answer) {
        ObjectNode shown = NODES.objectNode();
        shown.put(SUMMARY, cut(answer.get(SUMMARY).stringValue()));
        shown.put(LIKELY_CAUSE, cut(answer.get(LIKELY_CAUSE).stringValue()));
        ArrayNode fixes = shown.putArray(SUGGESTED_FIXES);
        for (JsonNode fix : answer.get(SUGGESTED_FIXES)) {
            String text = cut(fix.stringValue());
            if (!text.isEmpty() && fixes.size() < FIXES_MAX) {
                fixes.add(text);
            }
        }
        shown.put(CONFIDENCE, answer.get(CONFIDENCE).stringValue());
        return shown;
    }

    /** Without the spaces around it, at most {@value #WORDS_MAX} characters, never half of one. */
    private static String cut(String text) {
        String stripped = text.strip();
        if (stripped.length() <= WORDS_MAX) {
            return stripped;
        }
        int end = WORDS_MAX;
        if (Character.isHighSurrogate(stripped.charAt(end - 1))) {
            end--;
        }
        return stripped.substring(0, end) + "…";
    }

    /** What is asked of the model about a delivery. */
    AiPrompt promptFor(DeliveryView delivery, Diagnosis diagnosis) {
        Optional<Destination> destination = destinations.find(delivery.destinationId());
        String host = destination.map(found -> hostOf(found.getUrl())).orElse(null);
        List<DeliveryAttempt> all = attempts.findByDeliveryId(delivery.id());
        List<DeliveryAttempt> latest = all.subList(Math.max(0, all.size() - ATTEMPTS), all.size());
        Instant upTo = latest.isEmpty() ? Instant.now() : latest.getLast().getAttemptedAt();
        DiagnosisService.Recent recent =
                diagnoses.recent(delivery.destinationId(), delivery.id(), upTo);
        Optional<EventBody> body =
                deliveries
                        .findById(delivery.id())
                        // The id of the event is there without loading the event.
                        .flatMap(found -> events.body(found.getEvent().getId()));

        UserContent.Builder message =
                UserContent.builder()
                        .text(ASKED)
                        .text(
                                "The block \"diagnosis\" is what Postfly found by itself, without"
                                        + " a model, from the attempts of the delivery and the"
                                        + " other deliveries to the destination.")
                        .text(
                                "The block \"attempts\" has the latest attempts of the delivery,"
                                        + " up to %d, with what the destination answered, masked."
                                                .formatted(ATTEMPTS))
                        .text(
                                "The block \"destination\" has the host of the destination and"
                                        + " its settings, and the block \"recent\" counts the"
                                        + " deliveries to it in the %d hours up to the latest"
                                                .formatted(recent.hours())
                                        + " attempt.")
                        .text("The block \"event\" says what the body of the webhook is like.")
                        .data("diagnosis", diagnosisOf(diagnosis))
                        .data("delivery", deliveryOf(delivery))
                        .data("attempts", attemptsOf(latest))
                        .data("destination", destinationOf(destination.orElse(null), host))
                        .data("recent", recentOf(recent))
                        .data(
                                "event",
                                body.<JsonNode>map(found -> redactor.body(found.bytes()))
                                        .orElse(NODES.nullNode()));
        return AiPrompt.of(SYSTEM, message.build());
    }

    private static ObjectNode diagnosisOf(Diagnosis diagnosis) {
        ObjectNode told = NODES.objectNode();
        told.put("category", diagnosis.category());
        told.put("summary", diagnosis.summary());
        told.put("scope", diagnosis.scope());
        told.put("since", diagnosis.since().toString());
        told.put(
                "lastSucceededAt",
                diagnosis.lastSucceededAt() == null
                        ? null
                        : diagnosis.lastSucceededAt().toString());
        diagnosis.evidence().forEach(told.putArray("evidence")::add);
        diagnosis.suggestions().forEach(told.putArray("suggestions")::add);
        return told;
    }

    private static ObjectNode deliveryOf(DeliveryView delivery) {
        ObjectNode told = NODES.objectNode();
        told.put("state", delivery.state());
        told.put("attemptCount", delivery.attemptCount());
        told.put(
                "nextAttemptAt",
                delivery.nextAttemptAt() == null ? null : delivery.nextAttemptAt().toString());
        return told;
    }

    private ArrayNode attemptsOf(List<DeliveryAttempt> latest) {
        ArrayNode told = NODES.arrayNode();
        for (DeliveryAttempt attempt : latest) {
            ObjectNode one = told.addObject();
            one.put("attemptNumber", attempt.getAttemptNumber());
            one.put("attemptedAt", attempt.getAttemptedAt().toString());
            one.put("statusCode", attempt.getStatusCode());
            one.put("durationMs", attempt.getDurationMs());
            one.put("error", masked(attempt.getError()));
            one.set(
                    "responseHeaders",
                    attempt.getResponseHeaders() == null
                            ? NODES.nullNode()
                            : redactor.responseHeaders(attempt.getResponseHeaders()));
            one.put("responseSnippet", masked(attempt.getResponseSnippet()));
            one.put("ackStatus", attempt.getAckStatus());
            one.put("ackMessage", masked(attempt.getAckMessage()));
        }
        return told;
    }

    private static ObjectNode destinationOf(
            @Nullable Destination destination, @Nullable String host) {
        ObjectNode told = NODES.objectNode();
        if (destination == null) {
            told.put("gone", true);
            return told;
        }
        told.put("host", host);
        told.put("timeoutMs", destination.getTimeoutMs());
        told.put("maxConcurrency", destination.getMaxConcurrency());
        told.put("rateLimitPerMinute", destination.getRateLimitPerMinute());
        told.put("acknowledgesLater", destination.isAsyncAck());
        told.put("paused", destination.isPaused());
        return told;
    }

    private static ObjectNode recentOf(DiagnosisService.Recent recent) {
        ObjectNode told = NODES.objectNode();
        told.put("hours", recent.hours());
        told.put("succeeded", recent.succeeded());
        told.put("othersFailing", recent.othersFailing());
        return told;
    }

    /**
     * A text from the destination or about it, as the model may have it: an address in it with its
     * scheme and its host alone, masked, and cut at {@value Redactor#SNIPPET_MAX_BYTES} bytes.
     */
    private @Nullable String masked(@Nullable String text) {
        if (text == null) {
            return null;
        }
        return redactor.snippet(withoutPaths(text).getBytes(StandardCharsets.UTF_8));
    }

    /** The text with each address in it cut to its scheme and its host, which is all that goes. */
    static String withoutPaths(String text) {
        Matcher address = ADDRESS.matcher(text);
        StringBuilder out = new StringBuilder();
        while (address.find()) {
            String found = address.group();
            String host = hostOf(found);
            String scheme = found.substring(0, found.indexOf(':')).toLowerCase();
            address.appendReplacement(
                    out,
                    Matcher.quoteReplacement(host == null ? "[address]" : scheme + "://" + host));
        }
        address.appendTail(out);
        return out.toString();
    }

    /** The host of a URL, without its port, or {@code null} if it has none. */
    static @Nullable String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
