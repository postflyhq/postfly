package org.postfly.delivery;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.common.InvalidInputException;
import org.postfly.common.JsonFields;
import org.postfly.connections.Connection;
import org.postfly.logging.LogContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The acknowledgements of the destinations that acknowledge later: {@code POST /ack/{deliveryId}},
 * with the token of the attempt that took the delivery.
 *
 * <p>Whoever does not bring the token of the delivery learns nothing about it: an id that no
 * delivery has, a delivery that awaits nothing and a wrong token are answered alike. A token is new
 * for every attempt, so the token of an attempt before acknowledges nothing.
 *
 * <p>An acknowledgement ends the wait: the delivery succeeded, failed, or waits for another
 * attempt. It is noted on the attempt that took the delivery. Sent again, the same acknowledgement
 * is answered as the first one was and changes nothing. An acknowledgement that comes while the
 * answer {@code 202} is still on its way is held for a while, until the delivery awaits it.
 *
 * <p>When the time for the acknowledgement is up, the attempt counts as failed, and as one to try
 * again: the destination may have lost the work. The worker ends such waits ({@link
 * #endLateWaits}), and an acknowledgement that comes later ends its own wait so, before it is
 * refused. The answer does not depend on when the worker last looked.
 */
@Service
public class AckService {

    static final String STATUS = "status";
    static final String MESSAGE = "message";
    static final String RETRY = "retry";
    static final Set<String> FIELDS = Set.of(STATUS, MESSAGE, RETRY);

    /** The longest message of an acknowledgement, in characters. */
    static final int MESSAGE_MAX = 500;

    /** What a delivery that its destination acknowledged as failed says went wrong. */
    static final String FAILED_ERROR = "The destination acknowledged the delivery as failed.";

    /** What a delivery says went wrong whose destination did not acknowledge it in time. */
    static final String LATE_ERROR = "The destination did not acknowledge the delivery in time.";

    /** How many late waits {@link #endLateWaits} looks for at a time. */
    static final int LATE_AT_A_TIME = 100;

    static final String NOT_AWAITING = "not_awaiting_ack";

    static final String TOKEN_MESSAGE =
            "The token does not acknowledge a delivery here. Send the value of the header"
                    + " Postfly-Ack-Token of the request in Authorization: Bearer <token>, to the"
                    + " address of its header Postfly-Ack-Url.";

    static final String STATUS_MESSAGE = "The value of status must be succeeded or failed.";

    /** How long an acknowledgement waits for a delivery whose answer 202 is on its way. */
    static final Duration IN_FLIGHT_WAIT = Duration.ofSeconds(10);

    private static final Duration LOOK_AGAIN = Duration.ofMillis(200);

    /** What a token looks like: 32 bytes in Base64url, without padding. */
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");

    private static final Pattern BEARER = Pattern.compile("(?i)Bearer +(\\S+)");

    /** What a wrong token is held against, so that it costs as much as a right one would. */
    private static final byte[] NO_HASH = new byte[32];

    private static final Logger log = LoggerFactory.getLogger(AckService.class);

    private final DeliveryRepository deliveries;
    private final DeliveryAttemptRepository attempts;
    private final DeliveryMetrics metrics;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final Duration inFlightWait;
    private final DoubleSupplier roll;

    @Autowired
    AckService(
            DeliveryRepository deliveries,
            DeliveryAttemptRepository attempts,
            DeliveryMetrics metrics,
            TransactionTemplate transaction,
            Clock clock) {
        this(
                deliveries,
                attempts,
                metrics,
                transaction,
                clock,
                IN_FLIGHT_WAIT,
                () -> ThreadLocalRandom.current().nextDouble());
    }

    /**
     * @param inFlightWait how long an acknowledgement waits for a delivery that is still in flight
     * @param roll where in the jitter of the retry policy the next attempt falls, from 0 to 1
     */
    AckService(
            DeliveryRepository deliveries,
            DeliveryAttemptRepository attempts,
            DeliveryMetrics metrics,
            TransactionTemplate transaction,
            Clock clock,
            Duration inFlightWait,
            DoubleSupplier roll) {
        this.deliveries = deliveries;
        this.attempts = attempts;
        this.metrics = metrics;
        this.transaction = transaction;
        this.clock = clock;
        this.inFlightWait = inFlightWait;
        this.roll = roll;
    }

    /** What an acknowledgement says. */
    record Ack(AckStatus status, @Nullable String message, boolean retry) {}

    /** A delivery as an acknowledgement finds it. */
    private record AckTarget(
            UUID id,
            DeliveryState state,
            int attemptCount,
            byte @Nullable [] ackTokenHash,
            Connection connection) {

        static AckTarget of(Delivery delivery) {
            return new AckTarget(
                    delivery.getId(),
                    delivery.getState(),
                    delivery.getAttemptCount(),
                    delivery.getAckTokenHash(),
                    delivery.getConnection());
        }
    }

    /** The delivery after an acknowledgement. */
    public record Acked(UUID id, DeliveryState state) {}

    /**
     * Acknowledges a delivery.
     *
     * @param deliveryId the id of the delivery, as the address has it
     * @param authorization the header {@code Authorization} of the request, if it has one
     * @param body the body of the request
     * @throws ApiException with {@code 401} unless the token is the one of the delivery's latest
     *     attempt, and with {@code 409} if the delivery does not await an acknowledgement and this
     *     one is not the one that it got
     * @throws InvalidInputException if the body cannot be used
     */
    public Acked ack(String deliveryId, @Nullable String authorization, @Nullable JsonNode body) {
        UUID id = idOf(deliveryId);
        byte[] hash = hashOf(authorization);
        AckTarget target = matching(id, hash);
        LogContext.delivery(target.id());
        Ack ack = read(body);
        if (target.state() == DeliveryState.IN_FLIGHT) {
            target = afterTheAnswer(target, hash);
        }
        if (target.state() == DeliveryState.AWAITING_ACK) {
            Optional<DeliveryState> entered =
                    end(target, hash, ack.status(), ack.message(), ack.retry(), false);
            if (entered.isPresent()) {
                log.info(
                        "Delivery {} was acknowledged as {}, after attempt {}",
                        target.id(),
                        ack.status().value(),
                        target.attemptCount());
                return new Acked(target.id(), entered.get());
            }
            // Something ended the wait first, another acknowledgement or the worker, or the time
            // for it is up. The answer goes by what that left.
            target = matching(id, hash);
            if (target.state() == DeliveryState.AWAITING_ACK) {
                endLate(target);
                target = matching(id, hash);
            }
        }
        return repeated(target, ack);
    }

    /**
     * Ends the waits whose time is up, as failed attempts that are tried again on the schedule of
     * their connections, or fail for good after the last one. The worker calls this as it looks for
     * abandoned deliveries.
     *
     * @return how many waits it ended
     */
    public int endLateWaits() {
        int ended = 0;
        List<UUID> late;
        int endedOfThese;
        do {
            late = deliveries.findLateForAck(LATE_AT_A_TIME);
            endedOfThese = 0;
            for (UUID id : late) {
                Optional<AckTarget> target = deliveries.findForAck(id).map(AckTarget::of);
                if (target.isPresent() && endLate(target.get())) {
                    endedOfThese++;
                }
            }
            ended += endedOfThese;
            // A full batch has more behind it, unless none of it could be ended here: then what
            // is left waits for the next look.
        } while (late.size() == LATE_AT_A_TIME && endedOfThese > 0);
        return ended;
    }

    /**
     * Ends the wait of a delivery whose time to be acknowledged is up.
     *
     * @return whether it ended it: not if the delivery awaits nothing, or its time is not up
     */
    private boolean endLate(AckTarget target) {
        byte[] hash = target.ackTokenHash();
        if (target.state() != DeliveryState.AWAITING_ACK || hash == null) {
            return false;
        }
        Optional<DeliveryState> entered = end(target, hash, AckStatus.EXPIRED, null, true, true);
        entered.ifPresent(state ->
                log.info(
                        "Delivery {} was not acknowledged in time after attempt {}, and" + " is {}",
                        target.id(),
                        target.attemptCount(),
                        state));
        return entered.isPresent();
    }

    /** The answer to an acknowledgement of a delivery that awaits none. */
    private Acked repeated(AckTarget target, Ack ack) {
        boolean same =
                attempts.findByNumber(target.id(), target.attemptCount())
                        .filter(attempt -> ack.status().value().equals(attempt.getAckStatus()))
                        .filter(attempt -> Objects.equals(ack.message(), attempt.getAckMessage()))
                        .isPresent();
        if (same) {
            return new Acked(target.id(), target.state());
        }
        throw new ApiException(
                HttpStatus.CONFLICT,
                NOT_AWAITING,
                target.state() == DeliveryState.IN_FLIGHT
                        ? "This delivery is still being sent. Send the acknowledgement again once"
                                + " the answer 202 has arrived."
                        : "This delivery does not await an acknowledgement. details.state says"
                                + " what it is.",
                Map.of("state", target.state().name()));
    }

    /**
     * Ends the wait as an acknowledgement says, or as the end of its time does, and notes that on
     * the attempt.
     *
     * @param status what came of the wait
     * @param message what the destination said, if it said something
     * @param retry whether a failure is to be tried again
     * @param late whether the time for the acknowledgement must be up, or must not be
     * @return the state that the delivery entered, or empty if it no longer awaited this
     *     acknowledgement, or if its time was not as {@code late} says
     */
    private Optional<DeliveryState> end(
            AckTarget target,
            byte[] hash,
            AckStatus status,
            @Nullable String message,
            boolean retry,
            boolean late) {
        String error = late ? LATE_ERROR : FAILED_ERROR;
        DeliveryState state;
        Duration wait = null;
        if (status == AckStatus.SUCCEEDED) {
            state = DeliveryState.SUCCEEDED;
        } else if (!retry) {
            state = DeliveryState.FAILED;
        } else {
            DeliveryOutcome outcome =
                    RetryRules.decide(
                            new AttemptResult.Failure(error, true, null),
                            target.attemptCount(),
                            AttemptRunner.retryPolicy(target.connection()),
                            clock.instant(),
                            roll.getAsDouble());
            if (outcome instanceof DeliveryOutcome.Retry again) {
                state = DeliveryState.RETRYING;
                wait = again.delay();
            } else {
                state = DeliveryState.FAILED;
            }
        }
        Duration delay = wait;
        Boolean ended =
                transaction.execute(tx -> {
                    boolean changed;
                    if (late) {
                        changed =
                                deliveries.endLateWait(
                                        target.id(), target.attemptCount(), hash, error, delay);
                    } else {
                        changed =
                                switch (state) {
                                    case SUCCEEDED ->
                                            deliveries.ackSucceeded(
                                                    target.id(), target.attemptCount(), hash);
                                    case RETRYING ->
                                            deliveries.ackRetry(
                                                    target.id(),
                                                    target.attemptCount(),
                                                    hash,
                                                    error,
                                                    delay);
                                    default ->
                                            deliveries.ackFailed(
                                                    target.id(),
                                                    target.attemptCount(),
                                                    hash,
                                                    error);
                                };
                    }
                    if (!changed) {
                        return false;
                    }
                    attempts.noteAck(target.id(), target.attemptCount(), status.value(), message);
                    metrics.entered(state, 1);
                    metrics.acked(status);
                    return true;
                });
        return Boolean.TRUE.equals(ended) ? Optional.of(state) : Optional.empty();
    }

    /**
     * Waits a while for a delivery whose answer {@code 202} has not been stored yet: the
     * destination can acknowledge before Postfly has read its answer.
     *
     * @return the delivery as it is when it is no longer in flight, or after the wait
     */
    private AckTarget afterTheAnswer(AckTarget target, byte[] hash) {
        Instant until = clock.instant().plus(inFlightWait);
        AckTarget now = target;
        while (now.state() == DeliveryState.IN_FLIGHT && clock.instant().isBefore(until)) {
            try {
                Thread.sleep(LOOK_AGAIN);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            now = matching(target.id(), hash);
        }
        return now;
    }

    /**
     * The delivery whose latest attempt has the token of this hash.
     *
     * @throws ApiException with {@code 401} if there is none
     */
    private AckTarget matching(@Nullable UUID id, byte @Nullable [] hash) {
        Optional<AckTarget> found =
                id == null ? Optional.empty() : deliveries.findForAck(id).map(AckTarget::of);
        byte[] kept = found.map(AckTarget::ackTokenHash).orElse(null);
        // Compared in constant time, and also when there is nothing to compare with.
        boolean fits =
                MessageDigest.isEqual(kept == null ? NO_HASH : kept, hash == null ? NO_HASH : hash);
        if (!fits || kept == null || hash == null) {
            throw new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    ApiError.UNAUTHENTICATED,
                    TOKEN_MESSAGE,
                    Map.of(),
                    Map.of(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        }
        return found.get();
    }

    private static @Nullable UUID idOf(String text) {
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The hash of the token of the header, or {@code null} if it has no token. */
    private static byte @Nullable [] hashOf(@Nullable String authorization) {
        if (authorization == null) {
            return null;
        }
        var bearer = BEARER.matcher(authorization.strip());
        if (!bearer.matches() || !TOKEN.matcher(bearer.group(1)).matches()) {
            return null;
        }
        return AckToken.hash(bearer.group(1));
    }

    /** What the body of an acknowledgement says. */
    static Ack read(@Nullable JsonNode body) {
        JsonFields fields = JsonFields.of(body, FIELDS);
        String status = fields.text(STATUS);
        AckStatus ackStatus =
                switch (status == null ? "" : status) {
                    case "succeeded" -> AckStatus.SUCCEEDED;
                    case "failed" -> AckStatus.FAILED;
                    default -> throw new InvalidInputException(STATUS, STATUS_MESSAGE);
                };
        String message = fields.text(MESSAGE);
        if (message != null) {
            if (message.indexOf('\0') >= 0) {
                throw new InvalidInputException(
                        MESSAGE, "The message cannot have the character NUL.");
            }
            if (message.codePointCount(0, message.length()) > MESSAGE_MAX) {
                throw new InvalidInputException(
                        MESSAGE,
                        "The message can have up to %d characters.".formatted(MESSAGE_MAX));
            }
        }
        Boolean retry = fields.truth(RETRY);
        return new Ack(
                ackStatus, message, ackStatus == AckStatus.FAILED && Boolean.TRUE.equals(retry));
    }
}
