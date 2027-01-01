package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.text;
import static org.postfly.mcp.ToolSchemas.time;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.auth.ApiKeyRepository;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.ApiException;
import org.postfly.delivery.DeliveryRepository;
import org.postfly.delivery.RedeliveryService;
import org.postfly.destinations.Destination;
import org.postfly.destinations.DestinationRepository;
import org.postfly.destinations.DestinationService;
import org.postfly.mcp.ListFailedTool.FailedRow;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code bulk_retry}: retries the failed deliveries to a destination, as {@code POST
 * /api/deliveries/retry} does, in two calls. The first is a dry run: it changes nothing, and
 * answers how many deliveries it found, some of them, and a token. The second gives the token back
 * with the same arguments, and retries exactly what the dry run found ({@link McpConfirmation}).
 *
 * <p>A token is random, and is kept as its SHA-256 only. It confirms one dry run, for the key that
 * made it, with its arguments, once, and for {@link #VALID_FOR}. A token that does not is refused,
 * whatever is wrong with it, and is used up: a token that another key sends got out.
 */
@Component
class BulkRetryTool implements McpTool {

    static final String NAME = "bulk_retry";

    static final String DESTINATION_ID = "destinationId";
    static final String FROM = "from";
    static final String TO = "to";
    static final String CONFIRMATION_TOKEN = "confirmationToken";

    /** How long a dry run can be confirmed. */
    static final Duration VALID_FOR = Duration.ofMinutes(5);

    /** The most deliveries that one confirmation retries: the oldest that the dry run found. */
    static final int MAX_CONFIRMED = 10_000;

    /** How many of the deliveries a dry run shows. */
    static final int SAMPLE = 5;

    /** What a token starts with, so that it is known for what it is where it turns up. */
    static final String TOKEN_PREFIX = "pfc_";

    static final String CONFIRMATION_INVALID = "confirmation_invalid";

    static final String CONFIRMATION_INVALID_MESSAGE =
            "This confirmation token does not confirm this call. A token confirms one dry run of"
                    + " the same key with the same arguments, once and within 5 minutes. Call"
                    + " bulk_retry without it for a new dry run.";

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Retry failed deliveries",
                    """
                    Sends the deliveries to a destination that failed and were not sent again \
                    once more, those that failed between from and to if they are given. It takes \
                    two calls. Without confirmationToken it is a dry run that changes nothing: it \
                    says how many deliveries it found, shows some, and gives a token. Show that \
                    to the user, and only when they agree, call again with the same arguments and \
                    the token, within 5 minutes, which retries exactly what the dry run found.\
                    """,
                    ApiKeyScope.WRITE,
                    new Hints(false, false, true),
                    object(
                            fields(
                                    DESTINATION_ID,
                                    id("The id of the destination."),
                                    FROM,
                                    time("For the deliveries that failed at this time or later."),
                                    TO,
                                    time("For the deliveries that failed before this time."),
                                    CONFIRMATION_TOKEN,
                                    text("The token of the dry run, to retry what it found.", 100)),
                            DESTINATION_ID));

    private final DeliveryRepository deliveries;
    private final DestinationRepository destinations;
    private final ApiKeyRepository apiKeys;
    private final McpConfirmationRepository confirmations;
    private final RedeliveryService redeliveries;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    BulkRetryTool(
            DeliveryRepository deliveries,
            DestinationRepository destinations,
            ApiKeyRepository apiKeys,
            McpConfirmationRepository confirmations,
            RedeliveryService redeliveries,
            Clock clock) {
        this.deliveries = deliveries;
        this.destinations = destinations;
        this.apiKeys = apiKeys;
        this.confirmations = confirmations;
        this.redeliveries = redeliveries;
        this.clock = clock;
    }

    /**
     * What a dry run found.
     *
     * @param count how many deliveries failed and were not sent again, within the limits
     * @param confirmedCount how many of them the token retries: all of them, or the {@value
     *     #MAX_CONFIRMED} oldest, those that were stored first
     * @param sample some of those that the token retries, the newest first
     * @param confirmationToken the token, or {@code null} if the dry run found nothing
     * @param expiresAt until when the token confirms the dry run, or {@code null}
     */
    record DryRun(
            boolean dryRun,
            UUID destinationId,
            long count,
            int confirmedCount,
            List<FailedRow> sample,
            @Nullable String confirmationToken,
            @Nullable Instant expiresAt) {}

    /**
     * What a confirmed bulk retry did.
     *
     * @param confirmedCount how many deliveries the dry run found
     * @param retried how many of them were retried: those that were not retried since then, and are
     *     still there
     */
    record Retried(boolean dryRun, UUID destinationId, int confirmedCount, int retried) {}

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        Arguments arguments = Arguments.of(given, SPEC.inputSchema());
        UUID destinationId = arguments.requiredId(DESTINATION_ID);
        Instant from = inMicroseconds(arguments.time(FROM));
        Instant to = inMicroseconds(arguments.time(TO));
        String token = arguments.text(CONFIRMATION_TOKEN, 100);
        McpAgent agent = McpAgent.current();
        return token == null
                ? dryRun(agent, destinationId, from, to)
                : confirmed(agent, token, destinationId, from, to);
    }

    private Answer dryRun(
            McpAgent agent, UUID destinationId, @Nullable Instant from, @Nullable Instant to) {
        Destination destination =
                destinations
                        .findById(destinationId)
                        .orElseThrow(DestinationService::noSuchDestination);
        long count = deliveries.countFailed(destinationId, from, to);
        List<UUID> ids = deliveries.findFailedIds(destinationId, from, to, MAX_CONFIRMED);
        List<FailedRow> sample =
                deliveries
                        .findAllById(ids.subList(Math.max(0, ids.size() - SAMPLE), ids.size()))
                        .stream()
                        .map(ListFailedTool::rowOf)
                        .sorted(Comparator.comparing(FailedRow::id).reversed())
                        .toList();
        if (ids.isEmpty()) {
            return new Answer(
                    "No failed delivery to %s fits: there is nothing to retry."
                            .formatted(destination.getName()),
                    new DryRun(true, destinationId, count, 0, List.of(), null, null));
        }
        Instant now = clock.instant();
        confirmations.deleteExpired(now);
        String token = newToken();
        Instant expiresAt = now.plus(VALID_FOR);
        confirmations.save(
                new McpConfirmation(
                        hash(token),
                        apiKeys.getReferenceById(agent.key().keyId()),
                        destination,
                        from,
                        to,
                        ids,
                        now,
                        expiresAt));
        String limited =
                count > ids.size()
                        ? " The token retries the %,d oldest of them.".formatted(ids.size())
                        : "";
        return new Answer(
                ("A dry run, which changed nothing: %s to %s would be retried.%s To retry them,"
                                + " call bulk_retry again with the same arguments and"
                                + " confirmationToken, before %s.")
                        .formatted(
                                OverviewTool.count(count, "failed delivery"),
                                destination.getName(),
                                limited,
                                expiresAt),
                new DryRun(true, destinationId, count, ids.size(), sample, token, expiresAt));
    }

    private Answer confirmed(
            McpAgent agent,
            String token,
            UUID destinationId,
            @Nullable Instant from,
            @Nullable Instant to) {
        String hash = hash(token);
        McpConfirmation confirmation =
                confirmations
                        .findByTokenHash(hash)
                        // Used up here, whatever comes of it.
                        .filter(found -> confirmations.deleteByTokenHash(hash) == 1)
                        .orElseThrow(BulkRetryTool::invalid);
        // The ids are there without loading the key and the destination.
        if (!confirmation.getApiKey().getId().equals(agent.key().keyId())
                || !confirmation.getDestination().getId().equals(destinationId)
                || !Objects.equals(confirmation.getFailedFrom(), from)
                || !Objects.equals(confirmation.getFailedTo(), to)
                || !clock.instant().isBefore(confirmation.getExpiresAt())) {
            throw invalid();
        }
        List<UUID> ids = confirmation.getDeliveryIds();
        int retried = redeliveries.retryFailedAmong(destinationId, ids);
        String others =
                retried < ids.size()
                        ? " The others were retried since the dry run, or are gone."
                        : "";
        return new Answer(
                "%d of the %s that the dry run found %s retried.%s"
                        .formatted(
                                retried,
                                OverviewTool.count(ids.size(), "delivery"),
                                retried == 1 ? "was" : "were",
                                others),
                new Retried(false, destinationId, ids.size(), retried));
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The SHA-256 of a token, in hexadecimal: what is kept of it. */
    static String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java has SHA-256", e);
        }
    }

    /** As PostgreSQL keeps a moment: to the microsecond. */
    private static @Nullable Instant inMicroseconds(@Nullable Instant moment) {
        return moment == null ? null : moment.truncatedTo(ChronoUnit.MICROS);
    }

    private static ApiException invalid() {
        return new ApiException(
                HttpStatus.BAD_REQUEST, CONFIRMATION_INVALID, CONFIRMATION_INVALID_MESSAGE);
    }
}
