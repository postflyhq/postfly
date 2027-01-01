package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.oneOf;
import static org.postfly.mcp.ToolSchemas.text;

import java.time.ZoneId;
import java.time.ZoneOffset;
import org.postfly.auth.ApiKeyScope;
import org.postfly.stats.Activity;
import org.postfly.stats.ActivityService;
import org.postfly.stats.Period;
import org.postfly.stats.Stats;
import org.postfly.stats.StatsService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code get_stats}: the numbers of the dashboard, what the queue holds and what failed right now,
 * and what came in and was tried in a period, as the API counts them.
 */
@Component
class GetStatsTool implements McpTool {

    static final String NAME = "get_stats";

    static final String PERIOD = "period";
    static final String TIME_ZONE = "timeZone";

    /** The period of a call that names none: the last 24 hours. */
    static final Period DEFAULT_PERIOD = Period.DAY;

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Get stats",
                    """
                    The numbers behind the dashboard. Right now: how many deliveries wait, are \
                    being sent and wait for a retry, and how many failed and were not sent again, \
                    by destination. For a period back from now: how many webhooks each source \
                    received, and what the attempts came to (a 2xx status, another status, or no \
                    answer), in parts of an hour (24h), 6 hours (7d) or a day (30d) of the clock \
                    of a time zone.\
                    """,
                    ApiKeyScope.READ,
                    Hints.READ_ONLY,
                    object(
                            fields(
                                    PERIOD,
                                    oneOf(
                                            "The period, back from now: 24h by default.",
                                            Period.names()),
                                    TIME_ZONE,
                                    text(
                                            "The time zone whose hours and days the parts begin"
                                                    + " at, such as Europe/Berlin: UTC by default.",
                                            64))));

    private final StatsService stats;
    private final ActivityService activity;

    GetStatsTool(StatsService stats, ActivityService activity) {
        this.stats = stats;
        this.activity = activity;
    }

    record StatsResult(Stats.Queue queue, Stats.Failed failed, Activity activity) {}

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        Arguments arguments = Arguments.of(given, SPEC.inputSchema());
        Period period =
                Period.named(arguments.oneOf(PERIOD, Period.names(), DEFAULT_PERIOD.getName()))
                        .orElseThrow();
        ZoneId zone = arguments.timeZone(TIME_ZONE, ZoneOffset.UTC);
        Stats now = stats.now();
        StatsResult result = new StatsResult(now.queue(), now.failed(), activity.of(period, zone));
        return new Answer(summaryOf(result), result);
    }

    private static String summaryOf(StatsResult result) {
        long webhooks = 0;
        long succeeded = 0;
        long otherStatus = 0;
        long noAnswer = 0;
        for (Activity.Part part : result.activity().parts()) {
            webhooks += part.events().stream().mapToLong(Activity.SourceEvents::count).sum();
            succeeded += part.attempts().succeeded();
            otherStatus += part.attempts().otherStatus();
            noAnswer += part.attempts().noAnswer();
        }
        Stats.Queue queue = result.queue();
        return ("In the last %s: %s, and %s, of which %d got a 2xx status, %d another status and"
                        + " %d no answer. Now %d deliveries wait, %d are being sent, %d wait for a"
                        + " retry and %d failed.")
                .formatted(
                        result.activity().period(),
                        OverviewTool.count(webhooks, "webhook"),
                        OverviewTool.count(succeeded + otherStatus + noAnswer, "attempt"),
                        succeeded,
                        otherStatus,
                        noAnswer,
                        queue.pending(),
                        queue.inFlight(),
                        queue.retrying(),
                        result.failed().total());
    }
}
