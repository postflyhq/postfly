package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.oneOf;
import static org.postfly.mcp.ToolSchemas.text;
import static org.postfly.mcp.ToolSchemas.time;
import static org.postfly.mcp.ToolSchemas.wholeNumber;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.InvalidInputException;
import org.postfly.events.EventCursor;
import org.postfly.events.EventDeliveries;
import org.postfly.events.EventDeliveries.DeliveryCounts;
import org.postfly.events.EventService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code search_events}: the events, the newest first, narrowed as the list of the API narrows
 * them, a page at a time. A row has no headers and no body: {@code get_event} has them.
 */
@Component
class SearchEventsTool implements McpTool {

    static final String NAME = "search_events";

    static final String SOURCE_ID = "sourceId";
    static final String STATE = "state";
    static final String FROM = "from";
    static final String TO = "to";
    static final String SEARCH = "q";
    static final String CURSOR = "cursor";
    static final String LIMIT = "limit";

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 50;

    /** As long as a search of the API can be. */
    static final int MAX_SEARCH_LENGTH = 500;

    /** Longer than any cursor that the tool gives. */
    static final int MAX_CURSOR_LENGTH = 200;

    private final EventService events;
    private final List<String> states;
    private final Spec spec;

    SearchEventsTool(EventService events, EventDeliveries deliveries) {
        this.events = events;
        this.states = deliveries.states();
        this.spec =
                new Spec(
                        NAME,
                        "Search events",
                        """
                        Finds the webhooks that Postfly received, the newest first: by source, by \
                        the state of a delivery (FAILED for the events with a failed delivery), \
                        by the time they arrived, or by their id, dedupe key or the exact value of \
                        a header. Each row says how many deliveries the event has in each state. \
                        Call get_event for the headers, the body and the deliveries of one. For \
                        the next page, call again with the same arguments and nextCursor as \
                        cursor.\
                        """,
                        ApiKeyScope.READ,
                        Hints.READ_ONLY,
                        object(
                                fields(
                                        SOURCE_ID,
                                        id("The id of a source, for its events only."),
                                        STATE,
                                        oneOf(
                                                "For the events that have a delivery in this"
                                                        + " state.",
                                                states),
                                        FROM,
                                        time("For the events that arrived at this time or later."),
                                        TO,
                                        time("For the events that arrived before this time."),
                                        SEARCH,
                                        text(
                                                "For the event with this id or dedupe key, or the"
                                                        + " events with a header of exactly this"
                                                        + " value.",
                                                MAX_SEARCH_LENGTH),
                                        CURSOR,
                                        text(
                                                "The nextCursor of the page before.",
                                                MAX_CURSOR_LENGTH),
                                        LIMIT,
                                        wholeNumber(
                                                "How many events at most.",
                                                1,
                                                MAX_LIMIT,
                                                DEFAULT_LIMIT))));
    }

    /**
     * An event in a list, without what its sender wrote into it.
     *
     * @param verified whether the verifier of the source accepted the signature
     * @param bodySize how many bytes the body has
     * @param deliveries how many deliveries the event has, by their states
     */
    record EventRow(
            UUID id,
            UUID sourceId,
            Instant receivedAt,
            boolean verified,
            int bodySize,
            DeliveryCounts deliveries) {}

    /**
     * @param nextCursor the cursor of the next page, or {@code null} if there is none
     */
    record Found(List<EventRow> events, @Nullable String nextCursor) {}

    @Override
    public Spec spec() {
        return spec;
    }

    @Override
    public Answer call(JsonNode given) {
        Arguments arguments = Arguments.of(given, spec.inputSchema());
        String cursor = arguments.text(CURSOR, MAX_CURSOR_LENGTH);
        EventService.Page page =
                events.page(
                        new EventService.Query(
                                arguments.id(SOURCE_ID),
                                arguments.oneOf(STATE, states, null),
                                arguments.time(FROM),
                                arguments.time(TO),
                                arguments.text(SEARCH, MAX_SEARCH_LENGTH),
                                cursor == null
                                        ? null
                                        : EventCursor.decode(cursor)
                                                .orElseThrow(() ->
                                                        new InvalidInputException(
                                                                CURSOR,
                                                                "The value of cursor must be the"
                                                                        + " nextCursor of the page"
                                                                        + " before.")),
                                arguments.wholeNumber(LIMIT, 1, MAX_LIMIT, DEFAULT_LIMIT)));
        Found found =
                new Found(
                        page.events().stream()
                                .map(listed ->
                                        new EventRow(
                                                listed.event().id(),
                                                listed.event().sourceId(),
                                                listed.event().receivedAt(),
                                                listed.event().verified(),
                                                listed.event().bodySize(),
                                                listed.deliveries()))
                                .toList(),
                        page.next() == null ? null : page.next().encode());
        String summary =
                found.events().isEmpty()
                        ? "No event fits."
                        : OverviewTool.count(found.events().size(), "event")
                                + (found.nextCursor() == null
                                        ? "."
                                        : ", and more on the next page.");
        return new Answer(summary, found);
    }
}
