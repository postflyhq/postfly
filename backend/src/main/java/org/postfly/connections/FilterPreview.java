package org.postfly.connections;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.postfly.common.InvalidInputException;
import org.postfly.common.JsonFields;
import org.postfly.connections.filter.FilterRules;
import org.postfly.connections.filter.FilterSubject;
import org.postfly.connections.filter.InvalidFilterRulesException;
import org.postfly.events.EventService;
import org.postfly.sources.SourceRepository;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Holds filter rules against the most recent events of a source, and saves nothing: which of them a
 * connection with these rules would deliver. The rules are checked as those of a connection, and
 * matched as when an event arrives ({@link FilterRules#matches}), against the headers and the body
 * that the event was stored with. So a preview says what routing does with the same events.
 */
@Service
public class FilterPreview {

    static final String SAMPLE_SIZE = "sampleSize";

    /** The fields that a request for a preview can name. */
    public static final Set<String> FIELDS =
            Set.of(ConnectionService.SOURCE_ID, ConnectionService.FILTER_RULES, SAMPLE_SIZE);

    /** How many events a preview is held against at most, and how many if it does not say. */
    public static final int MAX_SAMPLE_SIZE = 500;

    public static final int DEFAULT_SAMPLE_SIZE = 100;

    /** How many ids of each kind a preview shows. */
    public static final int SAMPLE_IDS = 10;

    static final String NEEDS_A_SOURCE_MESSAGE =
            "A test of filter rules needs a source. Send its id as sourceId.";
    static final String NEEDS_RULES_MESSAGE =
            "Send the filter rules to test as filterRules: a list of rules, which can be empty.";

    private final SourceRepository sources;
    private final EventService events;

    FilterPreview(SourceRepository sources, EventService events) {
        this.sources = sources;
        this.events = events;
    }

    /**
     * The preview that a request asks for: the rules of {@code filterRules}, against the most
     * recent events of the source of {@code sourceId}, as many as {@code sampleSize} says.
     *
     * @throws InvalidInputException if the source does not exist, or a value cannot be used
     */
    public FilterPreviewView preview(JsonFields fields) {
        UUID sourceId =
                ConnectionService.id(
                                fields.withoutNulls(),
                                ConnectionService.SOURCE_ID,
                                NEEDS_A_SOURCE_MESSAGE)
                        .filter(sources::existsById)
                        .orElseThrow(() ->
                                new InvalidInputException(
                                        ConnectionService.SOURCE_ID,
                                        ConnectionService.NO_SUCH_SOURCE_MESSAGE));
        if (!fields.has(ConnectionService.FILTER_RULES)) {
            throw new InvalidInputException(ConnectionService.FILTER_RULES, NEEDS_RULES_MESSAGE);
        }
        FilterRules rules = checked(fields.list(ConnectionService.FILTER_RULES));
        Integer size = fields.wholeNumber(SAMPLE_SIZE, 1, MAX_SAMPLE_SIZE);
        return preview(sourceId, rules, size == null ? DEFAULT_SAMPLE_SIZE : size);
    }

    /**
     * The rules, checked as those of a connection are when it is saved.
     *
     * @param rules a JSON list of rules, or {@code null} for none
     * @throws InvalidFilterRulesException if a connection could not have the rules. The message
     *     says which rule is wrong and why, and repeats no value of it.
     */
    public static FilterRules checked(JsonNode rules) {
        return FilterRules.parse(ConnectionService.checkedRules(rules));
    }

    /**
     * @param rules rules that were checked as those of a connection
     * @param sampleSize how many of the most recent events at most
     */
    public FilterPreviewView preview(UUID sourceId, FilterRules rules, int sampleSize) {
        List<UUID> matchedIds = new ArrayList<>();
        List<UUID> unmatchedIds = new ArrayList<>();
        int[] matched = {0};
        int evaluated =
                events.eachRecent(
                        sourceId,
                        sampleSize,
                        event -> {
                            if (rules.matches(new FilterSubject(event.headers(), event.body()))) {
                                matched[0]++;
                                if (matchedIds.size() < SAMPLE_IDS) {
                                    matchedIds.add(event.id());
                                }
                            } else if (unmatchedIds.size() < SAMPLE_IDS) {
                                unmatchedIds.add(event.id());
                            }
                        });
        return new FilterPreviewView(
                evaluated, matched[0], List.copyOf(matchedIds), List.copyOf(unmatchedIds));
    }
}
