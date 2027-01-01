package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.text;
import static org.postfly.mcp.ToolSchemas.truth;
import static org.postfly.mcp.ToolSchemas.wholeNumber;

import org.postfly.auth.ApiKeyScope;
import org.postfly.common.JsonFields;
import org.postfly.common.Names;
import org.postfly.destinations.DestinationService;
import org.postfly.destinations.TimeoutLimit;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code create_destination}: creates a destination, as {@code POST /api/destinations} does,
 * without its headers and its signing secret. Those are secrets, and are set in the web UI.
 */
@Component
class CreateDestinationTool implements McpTool {

    static final String NAME = "create_destination";

    private final Spec spec;

    private final DestinationService destinations;

    CreateDestinationTool(DestinationService destinations, TimeoutLimit timeoutLimit) {
        this.destinations = destinations;
        this.spec = specWith(timeoutLimit);
    }

    /** What the tool takes, with the longest timeout that this instance allows. */
    private static Spec specWith(TimeoutLimit timeoutLimit) {
        return new Spec(
                NAME,
                "Create a destination",
                """
                Creates a destination: a URL that Postfly sends webhooks to, with retries. \
                Its headers, such as one with a token, and the secret that Postfly signs \
                what it sends with are set in the web UI of Postfly: no tool takes or gives \
                a secret. Connect a source to it with create_connection.\
                """,
                ApiKeyScope.WRITE,
                new Hints(false, false, false),
                object(
                        fields(
                                "name",
                                text("What the destination is called.", Names.MAX),
                                "url",
                                text(
                                        "The http or https URL that the webhooks are sent to.",
                                        DestinationService.URL_MAX),
                                "timeoutMs",
                                wholeNumber(
                                        "How long an attempt may take, in milliseconds.",
                                        DestinationService.TIMEOUT_MS_MIN,
                                        timeoutLimit.maxMs()),
                                "maxConcurrency",
                                wholeNumber(
                                        "How many deliveries may be under way to it at once.",
                                        1,
                                        DestinationService.MAX_CONCURRENCY_MAX),
                                "rateLimitPerMinute",
                                wholeNumber(
                                        "How many deliveries it may get in a minute, from each"
                                                + " instance of Postfly. No limit if left"
                                                + " out.",
                                        1,
                                        DestinationService.RATE_LIMIT_PER_MINUTE_MAX),
                                "asyncAck",
                                truth(
                                        "Whether it takes a delivery with 202 and acknowledges"
                                                + " it later, with a request to the URL in the"
                                                + " header Postfly-Ack-Url. false if left out."),
                                "ackTimeoutSeconds",
                                wholeNumber(
                                        "How long it has for an acknowledgement, in seconds."
                                                + " 1800 if left out.",
                                        DestinationService.ACK_TIMEOUT_SECONDS_MIN,
                                        DestinationService.ACK_TIMEOUT_SECONDS_MAX),
                                "paused",
                                truth("Whether it starts paused. false if left out.")),
                        "name",
                        "url"));
    }

    @Override
    public Spec spec() {
        return spec;
    }

    @Override
    public Answer call(JsonNode given) {
        DestinationRows.DestinationResult destination =
                DestinationRows.resultOf(
                        destinations.create(
                                JsonFields.of(
                                        given, ToolSchemas.propertiesOf(spec.inputSchema()))));
        return new Answer(
                "The destination %s was created.".formatted(destination.name()), destination);
    }
}
