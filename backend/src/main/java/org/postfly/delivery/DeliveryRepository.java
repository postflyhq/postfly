package org.postfly.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads deliveries and holds the statements of the delivery queue.
 *
 * <p>The queue statements are SQL. Each is a single statement that checks what it changes and takes
 * its times from the database's clock, which is what lets several workers and several instances of
 * Postfly share the queue. Where such a statement needs a value in another form than the caller has
 * it, a method with a body takes the caller's form and calls the statement.
 *
 * <p>The statements change rows behind Hibernate's back. Those that only change, and return nothing
 * to read, make Hibernate forget what it has read, so that a delivery read afterwards is read anew.
 */
public interface DeliveryRepository extends JpaRepository<Delivery, UUID> {

    /** What went wrong at an attempt that never came to a result. A delivery shows it. */
    String ATTEMPT_CUT_OFF =
            "The attempt was cut off: Postfly stopped or failed before it could store a result."
                    + " The destination may have received the request.";

    /** The deliveries of one event, oldest first. */
    List<Delivery> findByEventIdOrderById(UUID eventId);

    /**
     * How many deliveries each of the events has in each state. A state that an event has no
     * delivery in has no row, and neither has an event without a delivery.
     *
     * @param eventIds at least one id
     */
    @Query(
            """
            select new org.postfly.delivery.StateCount(d.event.id, d.state, count(d))
            from Delivery d
            where d.event.id in :eventIds
            group by d.event.id, d.state
            """)
    List<StateCount> countByEventAndState(Collection<UUID> eventIds);

    /**
     * How many deliveries wait for an attempt: for their first one ({@code PENDING}), or for
     * another one after one that failed ({@code RETRYING}). A state that no delivery is in has no
     * row.
     *
     * <p>This and the two counts below read the deliveries that are in those states and no others:
     * each asks for the states of one of the indexes {@code deliveries_due}, {@code
     * deliveries_inflight} and {@code deliveries_failed}. So they cost by what waits or failed, and
     * not by how many deliveries there are.
     */
    @Query(
            """
            select new org.postfly.delivery.WaitingCount(d.state, count(d))
            from Delivery d
            where d.state in (PENDING, RETRYING)
            group by d.state
            """)
    List<WaitingCount> countWaitingByState();

    /** How many deliveries a worker is sending right now. */
    @Query("select count(d) from Delivery d where d.state = IN_FLIGHT")
    long countInFlight();

    /**
     * How many deliveries await the acknowledgement of their destination, through the partial index
     * {@code deliveries_awaiting_ack}.
     */
    @Query("select count(d) from Delivery d where d.state = AWAITING_ACK")
    long countAwaitingAck();

    /**
     * How many deliveries are due: waiting, with their time come, to a destination that is not
     * paused. These are what {@link #claimDue} takes as the destinations have room, and by the same
     * clock, the database's. Through the index {@code deliveries_due}, so it costs by what waits.
     */
    @Query(
            value =
                    """
                    SELECT count(*)
                    FROM deliveries d
                    JOIN destinations dst ON dst.id = d.destination_id
                    WHERE d.state IN ('PENDING', 'RETRYING')
                      AND d.next_attempt_at <= now()
                      AND NOT dst.paused
                    """,
            nativeQuery = true)
    long countDue();

    /**
     * How many seconds the delivery that has been due the longest has been due, as {@link
     * #countDue} counts them, or 0 when none is.
     */
    @Query(
            value =
                    """
                    SELECT CAST(COALESCE(EXTRACT(EPOCH FROM now() - min(d.next_attempt_at)), 0)
                                AS double precision)
                    FROM deliveries d
                    JOIN destinations dst ON dst.id = d.destination_id
                    WHERE d.state IN ('PENDING', 'RETRYING')
                      AND d.next_attempt_at <= now()
                      AND NOT dst.paused
                    """,
            nativeQuery = true)
    double secondsDueTheLongest();

    /**
     * How many deliveries to each destination failed and were not sent again, with the moments at
     * which the first and the last of them failed. These are the deliveries that {@link
     * #retryFailed} retries: a failed one counts until a delivery repeats it. A destination without
     * one has no row.
     *
     * @return the destination with the most first, and of two with as many the older one
     */
    @Query(
            """
            select new org.postfly.delivery.FailedCount(
                d.destination.id, count(d), min(d.updatedAt), max(d.updatedAt))
            from Delivery d
            where d.state = FAILED
              and not exists (select 1 from Delivery r where r.replayOf = d)
            group by d.destination.id
            order by count(d) desc, d.destination.id
            """)
    List<FailedCount> countFailedByDestination();

    /**
     * The deliveries to a destination that failed and were not sent again, the one that failed last
     * first: those that {@link #countFailedByDestination} counts, through the partial index of the
     * failed ones.
     */
    @Query(
            """
            select d from Delivery d
            where d.destination.id = :destinationId
              and d.state = FAILED
              and not exists (select 1 from Delivery r where r.replayOf = d)
            order by d.updatedAt desc, d.id desc
            """)
    List<Delivery> findLatestFailed(UUID destinationId, Limit limit);

    /**
     * The deliveries that {@link #countFailedByDestination} counts, for each destination and each
     * status and words of their latest attempts: how many, when the first of them was first tried,
     * and when the first and the last of them failed. A delivery whose first attempt was cut off
     * before it was stored counts as tried when it was created.
     */
    @Query(
            """
            select new org.postfly.delivery.FailedGroupCount(
                d.destination.id, d.lastStatus, d.lastError, count(d),
                min(coalesce(a.attemptedAt, d.createdAt)), min(d.updatedAt), max(d.updatedAt))
            from Delivery d
            left join DeliveryAttempt a on a.delivery = d and a.attemptNumber = 1
            where d.state = FAILED
              and not exists (select 1 from Delivery r where r.replayOf = d)
            group by d.destination.id, d.lastStatus, d.lastError
            """)
    List<FailedGroupCount> countFailedByDestinationAndOutcome();

    /**
     * When the latest delivery to a destination that succeeded did so, up to a moment, through the
     * partial index of the deliveries that succeeded. The moment that a delivery succeeded is the
     * last time that it changed.
     *
     * @return the moment, or empty if Postfly keeps no such delivery
     */
    @Query(
            value =
                    """
                    SELECT max(updated_at) FROM deliveries
                    WHERE destination_id = :destinationId
                      AND state = 'SUCCEEDED'
                      AND updated_at <= :notAfter
                    """,
            nativeQuery = true)
    Optional<Instant> lastSucceededAt(UUID destinationId, Instant notAfter);

    /**
     * How many deliveries to a destination succeeded after one moment and up to another, counted up
     * to a limit, through the partial index of the deliveries that succeeded.
     */
    @Query(
            value =
                    """
                    SELECT count(*) FROM (
                      SELECT 1 FROM deliveries
                      WHERE destination_id = :destinationId
                        AND state = 'SUCCEEDED'
                        AND updated_at > :after
                        AND updated_at <= :upTo
                      LIMIT :limit
                    ) succeeded
                    """,
            nativeQuery = true)
    long countSucceeded(UUID destinationId, Instant after, Instant upTo, int limit);

    /**
     * The deliveries to a destination that failed or wait for a retry, and have attempts after a
     * moment, but one of them: how many there are for each status and words of their latest
     * attempt, and when the first of those attempts was made. A delivery that failed counts also
     * when a retry repeats it.
     */
    @Query(
            """
            select new org.postfly.delivery.FailingGroup(
                d.lastStatus, d.lastError, count(distinct d), min(a.attemptedAt))
            from DeliveryAttempt a join a.delivery d
            where d.destination.id = :destinationId
              and d.id <> :except
              and d.state in (FAILED, RETRYING)
              and d.updatedAt > :after
              and a.attemptedAt > :after
            group by d.lastStatus, d.lastError
            """)
    List<FailingGroup> failingAfter(UUID destinationId, UUID except, Instant after);

    /**
     * Stores a new delivery. A pending delivery is due at once, by the database's clock, which is
     * also the clock that later decides whether it is due. A filtered delivery is never due.
     *
     * @return the id of the new delivery
     */
    default UUID insert(NewDelivery delivery) {
        return insert(
                delivery.eventId(),
                delivery.connectionId(),
                delivery.destinationId(),
                delivery.state().name(),
                delivery.origin().dbValue(),
                delivery.replayOf(),
                delivery.state() == DeliveryState.PENDING);
    }

    /** The statement behind {@link #insert(NewDelivery)}, which is the one to call. */
    @Query(
            value =
                    """
                    INSERT INTO deliveries
                      (event_id, connection_id, destination_id, state, origin, replay_of,
                       next_attempt_at)
                    VALUES
                      (:eventId, :connectionId, :destinationId, :state, :origin, :replayOf,
                       CASE WHEN :dueNow THEN now() END)
                    RETURNING id
                    """,
            nativeQuery = true)
    UUID insert(
            UUID eventId,
            UUID connectionId,
            UUID destinationId,
            String state,
            String origin,
            UUID replayOf,
            boolean dueNow);

    /**
     * The latest delivery that repeats this one: a retry of it, or a replay of its event through
     * its connection that came after it.
     */
    Optional<Delivery> findFirstByReplayOfIdOrderByIdDesc(UUID replayOfId);

    /**
     * Sends a failed delivery again, as a new delivery of the same event through the same
     * connection. The new one is due at once and starts with no attempts. The failed one stays as
     * it is.
     *
     * <p>A delivery is retried while it is the last word on its event and its connection: it
     * failed, and no delivery repeats it yet. Of two calls at the same moment one stores the retry.
     * The database sees to that, with the index {@code deliveries_retry_of}.
     *
     * @return the id of the new delivery, or empty if nothing was stored: there is no delivery with
     *     this id, it did not fail, or a delivery repeats it already
     */
    @Query(
            value =
                    """
                    INSERT INTO deliveries
                      (event_id, connection_id, destination_id, state, origin, replay_of,
                       next_attempt_at)
                    SELECT d.event_id, d.connection_id, d.destination_id, 'PENDING',
                           'manual_retry', d.id, now()
                    FROM deliveries d
                    WHERE d.id = :id
                      AND d.state = 'FAILED'
                      AND NOT EXISTS (SELECT 1 FROM deliveries r WHERE r.replay_of = d.id)
                    ON CONFLICT (replay_of) WHERE origin = 'manual_retry' DO NOTHING
                    RETURNING id
                    """,
            nativeQuery = true)
    Optional<UUID> retry(UUID id);

    /**
     * Sends the failed deliveries to a destination again, each as {@link #retry} does it: those
     * that no delivery repeats yet. Calling this twice retries nothing twice.
     *
     * <p>The limits by time go by when a delivery failed. Each can be {@code null}, and then it
     * does not limit.
     *
     * <p>The retries are stored in the order of the deliveries that they repeat, the oldest first.
     * So two calls at the same moment come to the same delivery in the same order: the second one
     * waits there for the first, and neither waits for the other in a circle.
     *
     * @param since for the deliveries that failed at this moment or later
     * @param until for the deliveries that failed before this moment
     * @return how many deliveries were retried
     */
    @Transactional
    @Modifying
    @Query(
            value =
                    """
                    INSERT INTO deliveries
                      (event_id, connection_id, destination_id, state, origin, replay_of,
                       next_attempt_at)
                    SELECT d.event_id, d.connection_id, d.destination_id, 'PENDING',
                           'manual_retry', d.id, now()
                    FROM deliveries d
                    WHERE d.destination_id = :destinationId
                      AND d.state = 'FAILED'
                      AND (CAST(:since AS timestamptz) IS NULL OR d.updated_at >= :since)
                      AND (CAST(:until AS timestamptz) IS NULL OR d.updated_at < :until)
                      AND NOT EXISTS (SELECT 1 FROM deliveries r WHERE r.replay_of = d.id)
                    ORDER BY d.id
                    ON CONFLICT (replay_of) WHERE origin = 'manual_retry' DO NOTHING
                    """,
            nativeQuery = true)
    int retryFailed(UUID destinationId, Instant since, Instant until);

    /**
     * How many deliveries {@link #retryFailed} would retry, with the same arguments.
     *
     * @param since for the deliveries that failed at this moment or later, or {@code null}
     * @param until for the deliveries that failed before this moment, or {@code null}
     */
    @Query(
            value =
                    """
                    SELECT count(*)
                    FROM deliveries d
                    WHERE d.destination_id = :destinationId
                      AND d.state = 'FAILED'
                      AND (CAST(:since AS timestamptz) IS NULL OR d.updated_at >= :since)
                      AND (CAST(:until AS timestamptz) IS NULL OR d.updated_at < :until)
                      AND NOT EXISTS (SELECT 1 FROM deliveries r WHERE r.replay_of = d.id)
                    """,
            nativeQuery = true)
    long countFailed(UUID destinationId, Instant since, Instant until);

    /**
     * The ids of the deliveries that {@link #retryFailed} would retry, with the same arguments, in
     * the order in which it retries them, the oldest first, and no more than {@code limit}.
     */
    @Query(
            value =
                    """
                    SELECT d.id
                    FROM deliveries d
                    WHERE d.destination_id = :destinationId
                      AND d.state = 'FAILED'
                      AND (CAST(:since AS timestamptz) IS NULL OR d.updated_at >= :since)
                      AND (CAST(:until AS timestamptz) IS NULL OR d.updated_at < :until)
                      AND NOT EXISTS (SELECT 1 FROM deliveries r WHERE r.replay_of = d.id)
                    ORDER BY d.id
                    LIMIT :limit
                    """,
            nativeQuery = true)
    List<UUID> findFailedIds(UUID destinationId, Instant since, Instant until, int limit);

    /**
     * Retries the failed deliveries to a destination that nothing repeats yet, among these: those
     * that a dry run found ({@link #findFailedIds}). A delivery of them that was retried since
     * then, or that is gone, is left out. As {@link #retryFailed}, in the order of the deliveries
     * that the retries repeat.
     *
     * @return how many deliveries were retried
     */
    @Transactional
    @Modifying
    @Query(
            value =
                    """
                    INSERT INTO deliveries
                      (event_id, connection_id, destination_id, state, origin, replay_of,
                       next_attempt_at)
                    SELECT d.event_id, d.connection_id, d.destination_id, 'PENDING',
                           'manual_retry', d.id, now()
                    FROM deliveries d
                    WHERE d.destination_id = :destinationId
                      AND d.id IN (:ids)
                      AND d.state = 'FAILED'
                      AND NOT EXISTS (SELECT 1 FROM deliveries r WHERE r.replay_of = d.id)
                    ORDER BY d.id
                    ON CONFLICT (replay_of) WHERE origin = 'manual_retry' DO NOTHING
                    """,
            nativeQuery = true)
    int retryFailedAmong(UUID destinationId, Collection<UUID> ids);

    /**
     * Keeps the events of the deliveries that {@link #retryFailedAmong} would retry, with the same
     * arguments, from being deleted until the calling transaction ends, as {@link
     * #lockEventsOfFailed} does for {@link #retryFailed}.
     *
     * @return the ids of those events, each one once
     */
    @Query(
            value =
                    """
                    SELECT id FROM events
                    WHERE id IN (
                      SELECT d.event_id
                      FROM deliveries d
                      WHERE d.destination_id = :destinationId
                        AND d.id IN (:ids)
                        AND d.state = 'FAILED'
                        AND NOT EXISTS (SELECT 1 FROM deliveries r WHERE r.replay_of = d.id))
                    ORDER BY id
                    FOR KEY SHARE
                    """,
            nativeQuery = true)
    List<UUID> lockEventsOfFailedAmong(UUID destinationId, Collection<UUID> ids);

    /**
     * Keeps the events of the deliveries that {@link #retryFailed} would retry, with the same
     * arguments, from being deleted until the calling transaction ends. Old events are deleted by
     * themselves, without their source, and a retry of a delivery whose event is gone would fail.
     *
     * @return the ids of those events, each one once
     */
    @Query(
            value =
                    """
                    SELECT id FROM events
                    WHERE id IN (
                      SELECT d.event_id
                      FROM deliveries d
                      WHERE d.destination_id = :destinationId
                        AND d.state = 'FAILED'
                        AND (CAST(:since AS timestamptz) IS NULL OR d.updated_at >= :since)
                        AND (CAST(:until AS timestamptz) IS NULL OR d.updated_at < :until)
                        AND NOT EXISTS (SELECT 1 FROM deliveries r WHERE r.replay_of = d.id))
                    ORDER BY id
                    FOR KEY SHARE
                    """,
            nativeQuery = true)
    List<UUID> lockEventsOfFailed(UUID destinationId, Instant since, Instant until);

    /**
     * Takes deliveries that are due off the queue for sending: the longest due first, at most
     * {@code limit} of them. Each one becomes {@code IN_FLIGHT} and its attempt count goes up by
     * one, so the count is the number of the attempt that the caller is about to make.
     *
     * <p>A delivery is due when it is pending or waiting for a retry and its time has come, by the
     * database's clock. Deliveries to a paused destination stay where they are.
     *
     * <p>A destination gets no more than it has room for: the number of deliveries that may be in
     * flight to it at once, less those that the caller says it has in flight there already. One
     * with a rate limit also gets no more than is left of it: the number of deliveries that it may
     * get in a minute, less those that the caller says it has claimed for it in the last minute.
     * What does not fit stays in the queue, due as before, with its attempts as they were, and does
     * not keep the deliveries to other destinations waiting.
     *
     * <p>No delivery is handed out twice: callers that claim at the same moment, in this instance
     * or in another one, get different deliveries. A claim does not last for ever. It ends at
     * {@link Delivery#getLockedUntil()}, which is the time one attempt may take at the destination
     * plus {@code leaseMargin}. The caller has until then to store the result of the attempt. After
     * that the delivery counts as abandoned and is put back in the queue.
     *
     * <p>Call this outside a transaction, as the worker does. Inside one, a delivery that the
     * transaction has read before comes back as it was read then, not as the claim left it.
     *
     * @param leaseMargin the time a caller has on top of the destination's timeout
     * @param inFlight how many deliveries the caller has in flight right now, by the id of their
     *     destination. A destination that is left out has none.
     * @param claimedInTheLastMinute how many deliveries the caller has claimed in the last minute,
     *     by the id of their destination. A destination that is left out has had none.
     * @return the claimed deliveries, the longest due first
     */
    default List<Delivery> claimDue(
            int limit,
            Duration leaseMargin,
            Map<UUID, Integer> inFlight,
            Map<UUID, Integer> claimedInTheLastMinute) {
        if (limit <= 0) {
            return List.of();
        }
        Busy busy = Busy.of(inFlight, claimedInTheLastMinute);
        return claimDue(limit, leaseMargin.toMillis(), busy.ids(), busy.inFlight(), busy.claimed());
    }

    /** As {@link #claimDue(int, Duration, Map, Map)}, for a caller that has claimed none lately. */
    default List<Delivery> claimDue(int limit, Duration leaseMargin, Map<UUID, Integer> inFlight) {
        return claimDue(limit, leaseMargin, inFlight, Map.of());
    }

    /**
     * The statement behind {@link #claimDue(int, Duration, Map, Map)}, which is the one to call.
     *
     * <p>It goes through the destinations and takes from each one the deliveries it has room for,
     * the longest due first. With the index on the destination and the due time, that reads only
     * what it takes, however many deliveries wait. The longest due of all these are claimed.
     *
     * <p>SKIP LOCKED passes over the rows that another claim is taking right now, instead of
     * waiting for them. A row that another claim took just before is seen in its new state,
     * IN_FLIGHT, and so is not due any more.
     *
     * <p>A caller without a transaction gets one for this statement, so that the claim is committed
     * whatever the connection pool does with statements outside a transaction.
     *
     * @param destinationIds the destinations that the caller has deliveries in flight to, or has
     *     claimed deliveries for in the last minute
     * @param inFlight how many are in flight, in the same order
     * @param claimed how many were claimed in the last minute, in the same order
     */
    @Transactional
    @Query(
            value =
                    """
                    WITH due AS (
                      SELECT next.id, next.due_at, dst.timeout_ms
                      FROM destinations dst
                      LEFT JOIN unnest(CAST(:destinationIds AS uuid[]), CAST(:inFlight AS int[]),
                                       CAST(:claimed AS int[]))
                        AS busy (destination_id, in_flight, claimed)
                        ON busy.destination_id = dst.id
                      CROSS JOIN LATERAL (
                        SELECT d.id, d.next_attempt_at AS due_at
                        FROM deliveries d
                        WHERE d.destination_id = dst.id
                          AND d.state IN ('PENDING', 'RETRYING')
                          AND d.next_attempt_at <= now()
                        ORDER BY d.next_attempt_at
                        LIMIT LEAST(
                          GREATEST(dst.max_concurrency - COALESCE(busy.in_flight, 0), 0),
                          GREATEST(
                            COALESCE(dst.rate_limit_per_minute - COALESCE(busy.claimed, 0), :limit),
                            0),
                          :limit)
                        FOR UPDATE SKIP LOCKED
                      ) next
                      WHERE NOT dst.paused
                      ORDER BY next.due_at
                      LIMIT :limit
                    ),
                    claimed AS (
                      UPDATE deliveries d
                      SET state = 'IN_FLIGHT',
                          attempt_count = d.attempt_count + 1,
                          next_attempt_at = NULL,
                          locked_until =
                            now() + (due.timeout_ms + :marginMs) * interval '1 millisecond',
                          updated_at = now()
                      FROM due
                      WHERE d.id = due.id
                      RETURNING d.*, due.due_at
                    )
                    SELECT * FROM claimed ORDER BY due_at, id
                    """,
            nativeQuery = true)
    List<Delivery> claimDue(
            int limit, long marginMs, UUID[] destinationIds, Integer[] inFlight, Integer[] claimed);

    /**
     * The limits that hold back deliveries that are due, at the destinations that the caller has
     * deliveries in flight to or has claimed deliveries for in the last minute: each time that such
     * a destination is at its limit of deliveries in flight ({@code concurrency}), or at its rate
     * limit ({@code rate}), and has a delivery that is due. A paused destination is left out.
     *
     * @param inFlight as for {@link #claimDue(int, Duration, Map, Map)}
     * @param claimedInTheLastMinute as for {@link #claimDue(int, Duration, Map, Map)}
     * @return the name of each limit that holds a destination back, once for each destination
     */
    default List<String> heldBack(
            Map<UUID, Integer> inFlight, Map<UUID, Integer> claimedInTheLastMinute) {
        Busy busy = Busy.of(inFlight, claimedInTheLastMinute);
        if (busy.ids().length == 0) {
            return List.of();
        }
        return heldBack(busy.ids(), busy.inFlight(), busy.claimed());
    }

    /** The statement behind {@link #heldBack(Map, Map)}, which is the one to call. */
    @Query(
            value =
                    """
                    SELECT held.name
                    FROM unnest(CAST(:destinationIds AS uuid[]), CAST(:inFlight AS int[]),
                                CAST(:claimed AS int[]))
                      AS busy (destination_id, in_flight, claimed)
                    JOIN destinations dst ON dst.id = busy.destination_id
                    CROSS JOIN LATERAL (VALUES
                      ('concurrency', busy.in_flight >= dst.max_concurrency),
                      ('rate', busy.claimed >= dst.rate_limit_per_minute)
                    ) AS held (name, holds)
                    WHERE held.holds
                      AND NOT dst.paused
                      AND EXISTS (
                        SELECT 1
                        FROM deliveries d
                        WHERE d.destination_id = dst.id
                          AND d.state IN ('PENDING', 'RETRYING')
                          AND d.next_attempt_at <= now())
                    """,
            nativeQuery = true)
    List<String> heldBack(UUID[] destinationIds, Integer[] inFlight, Integer[] claimed);

    /**
     * What a caller has under way at its destinations, as the statements of the queue take it: one
     * id for each destination that has either, with 0 for what it lacks.
     */
    record Busy(UUID[] ids, Integer[] inFlight, Integer[] claimed) {

        static Busy of(Map<UUID, Integer> inFlight, Map<UUID, Integer> claimed) {
            // Copied first: the worker's attempts change the map of what is in flight while this
            // reads it.
            Map<UUID, Integer> flying = Map.copyOf(inFlight);
            Set<UUID> ids = new LinkedHashSet<>(flying.keySet());
            ids.addAll(claimed.keySet());
            UUID[] all = ids.toArray(UUID[]::new);
            Integer[] inFlightCounts = new Integer[all.length];
            Integer[] claimedCounts = new Integer[all.length];
            for (int i = 0; i < all.length; i++) {
                inFlightCounts[i] = flying.getOrDefault(all[i], 0);
                claimedCounts[i] = claimed.getOrDefault(all[i], 0);
            }
            return new Busy(all, inFlightCounts, claimedCounts);
        }
    }

    /**
     * The claimed delivery with its event, its connection and its destination, all loaded in one
     * go, so that they can be read without a transaction.
     *
     * @param attemptNumber the delivery's attempt count as the claim returned it
     * @return the delivery, or nothing if the claim is no longer the caller's: it ran out and the
     *     delivery went back in the queue, or the delivery is gone
     */
    @Query(
            """
            SELECT d FROM Delivery d
            JOIN FETCH d.event
            JOIN FETCH d.connection
            JOIN FETCH d.destination
            WHERE d.id = :id
              AND d.state = org.postfly.delivery.DeliveryState.IN_FLIGHT
              AND d.attemptCount = :attemptNumber
            """)
    Optional<Delivery> findClaimed(UUID id, int attemptNumber);

    /**
     * Ends a claimed attempt with the delivery delivered.
     *
     * <p>This and the two methods after it change the delivery only while the claim is still the
     * caller's: the delivery is in flight, and its attempt count is the one the claim returned.
     * They return whether they changed it. {@code false} means that the claim ran out and the
     * delivery went back in the queue, or that the delivery is gone.
     *
     * @param attemptNumber the delivery's attempt count as the claim returned it
     * @param status the HTTP status of the destination's answer
     */
    default boolean succeed(UUID id, int attemptNumber, int status) {
        return finish(id, attemptNumber, DeliveryState.SUCCEEDED.name(), status, null, false, 0)
                > 0;
    }

    /**
     * Ends a claimed attempt that failed, and makes the delivery due again after the delay. See
     * {@link #succeed} for the return value.
     *
     * @param status the HTTP status of the destination's answer, or {@code null} if there was none
     * @param error what went wrong if there was no answer, otherwise {@code null}
     */
    default boolean retryLater(
            UUID id, int attemptNumber, Integer status, String error, Duration delay) {
        return finish(
                        id,
                        attemptNumber,
                        DeliveryState.RETRYING.name(),
                        status,
                        error,
                        true,
                        delay.toMillis())
                > 0;
    }

    /**
     * Ends a claimed attempt that failed, with the delivery failed for good. See {@link #succeed}
     * for the return value.
     *
     * @param status the HTTP status of the destination's answer, or {@code null} if there was none
     * @param error what went wrong if there was no answer, otherwise {@code null}
     */
    default boolean fail(UUID id, int attemptNumber, Integer status, String error) {
        return finish(id, attemptNumber, DeliveryState.FAILED.name(), status, error, false, 0) > 0;
    }

    /**
     * Ends a claimed attempt at a destination that took the delivery with 202 and acknowledges it
     * later: the delivery awaits the acknowledgement until the time is over. See {@link #succeed}
     * for the return value.
     *
     * @param status the HTTP status of the destination's answer
     * @param ackTimeout how long the destination has for the acknowledgement
     */
    default boolean awaitAck(UUID id, int attemptNumber, int status, Duration ackTimeout) {
        return awaitAck(id, attemptNumber, status, ackTimeout.toMillis()) > 0;
    }

    /**
     * The statement behind {@link #awaitAck(UUID, int, int, Duration)}, which is the one to call.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    """
                    UPDATE deliveries
                    SET state = 'AWAITING_ACK',
                        ack_deadline = now() + :ackTimeoutMs * interval '1 millisecond',
                        next_attempt_at = NULL,
                        locked_until = NULL,
                        last_status = :status,
                        last_error = NULL,
                        updated_at = now()
                    WHERE id = :id
                      AND state = 'IN_FLIGHT'
                      AND attempt_count = :attemptNumber
                    """,
            nativeQuery = true)
    int awaitAck(UUID id, int attemptNumber, int status, long ackTimeoutMs);

    /**
     * Keeps the hash of the token that a claimed attempt is about to carry, before the request is
     * sent, so that the acknowledgement can be held against it. It replaces the hash of the attempt
     * before, whose token then acknowledges nothing.
     *
     * @param attemptNumber the delivery's attempt count as the claim returned it
     * @return {@code 1} while the claim is the caller's, {@code 0} when it is not: then do not send
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    """
                    UPDATE deliveries
                    SET ack_token_hash = :hash
                    WHERE id = :id
                      AND state = 'IN_FLIGHT'
                      AND attempt_count = :attemptNumber
                    """,
            nativeQuery = true)
    int holdAckToken(UUID id, int attemptNumber, byte[] hash);

    /**
     * The statement behind {@link #succeed}, {@link #retryLater} and {@link #fail}, which are the
     * ones to call.
     *
     * @param retry whether the delivery is due again, after {@code delayMs}
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    """
                    UPDATE deliveries
                    SET state = :state,
                        next_attempt_at =
                          CASE WHEN :retry THEN now() + :delayMs * interval '1 millisecond' END,
                        locked_until = NULL,
                        last_status = :status,
                        last_error = :error,
                        updated_at = now()
                    WHERE id = :id
                      AND state = 'IN_FLIGHT'
                      AND attempt_count = :attemptNumber
                    """,
            nativeQuery = true)
    int finish(
            UUID id,
            int attemptNumber,
            String state,
            Integer status,
            String error,
            boolean retry,
            long delayMs);

    /**
     * A delivery with what an acknowledgement needs of it: the connection, whose retry policy says
     * whether a delivery that failed is tried again.
     */
    @Query(
            """
            SELECT d FROM Delivery d
            JOIN FETCH d.connection
            WHERE d.id = :id
            """)
    Optional<Delivery> findForAck(UUID id);

    /**
     * Ends the wait of a delivery whose destination acknowledged it as done.
     *
     * <p>This and the two methods after it change the delivery only while it awaits the
     * acknowledgement of this attempt, with this token, and its time for it is not up: it awaits an
     * acknowledgement, its attempt count is the one that the acknowledgement was read with, the
     * hash is the one of its token, and its {@code ack_deadline} is not over, by the database's
     * clock. They return whether they changed it. {@code false} means that something else ended the
     * wait first, another acknowledgement or the worker, or that the time is up.
     *
     * @param attemptNumber the delivery's attempt count when the acknowledgement was read
     * @param hash the SHA-256 of the token that the acknowledgement brought
     */
    default boolean ackSucceeded(UUID id, int attemptNumber, byte[] hash) {
        return endWait(
                        id,
                        attemptNumber,
                        hash,
                        DeliveryState.SUCCEEDED.name(),
                        null,
                        false,
                        0,
                        false)
                > 0;
    }

    /**
     * Ends the wait of a delivery whose destination acknowledged it as failed and asked for another
     * attempt: it is due again after the delay. See {@link #ackSucceeded} for the return value.
     *
     * @param error what the delivery says went wrong, in Postfly's words
     */
    default boolean ackRetry(
            UUID id, int attemptNumber, byte[] hash, String error, Duration delay) {
        return endWait(
                        id,
                        attemptNumber,
                        hash,
                        DeliveryState.RETRYING.name(),
                        error,
                        true,
                        delay.toMillis(),
                        false)
                > 0;
    }

    /**
     * Ends the wait of a delivery whose destination acknowledged it as failed, for good. See {@link
     * #ackSucceeded} for the return value.
     *
     * @param error what the delivery says went wrong, in Postfly's words
     */
    default boolean ackFailed(UUID id, int attemptNumber, byte[] hash, String error) {
        return endWait(id, attemptNumber, hash, DeliveryState.FAILED.name(), error, false, 0, false)
                > 0;
    }

    /**
     * The ids of the deliveries whose time to be acknowledged is up, by the database's clock, the
     * longest overdue first.
     *
     * @param limit how many to return at most
     */
    @Query(
            value =
                    """
                    SELECT id
                    FROM deliveries
                    WHERE state = 'AWAITING_ACK'
                      AND ack_deadline < now()
                    ORDER BY ack_deadline
                    LIMIT :limit
                    """,
            nativeQuery = true)
    List<UUID> findLateForAck(int limit);

    /**
     * Ends the wait of a delivery whose time to be acknowledged is up: it is due again after the
     * delay, or it failed for good without one. It changes the delivery only while it awaits the
     * acknowledgement of this attempt, as {@link #ackSucceeded} does, and only once the time is up.
     *
     * @param attemptNumber the delivery's attempt count when it was found
     * @param hash the SHA-256 of the token of that attempt
     * @param error what the delivery says went wrong, in Postfly's words
     * @param delay the wait until the next attempt, or {@code null} if there is none
     * @return whether it changed the delivery
     */
    default boolean endLateWait(
            UUID id, int attemptNumber, byte[] hash, String error, @Nullable Duration delay) {
        DeliveryState state = delay == null ? DeliveryState.FAILED : DeliveryState.RETRYING;
        return endWait(
                        id,
                        attemptNumber,
                        hash,
                        state.name(),
                        error,
                        delay != null,
                        delay == null ? 0 : delay.toMillis(),
                        true)
                > 0;
    }

    /**
     * The statement behind {@link #ackSucceeded}, {@link #ackRetry}, {@link #ackFailed} and {@link
     * #endLateWait}, which are the ones to call. The status of the answer that took the delivery
     * stays.
     *
     * @param late whether the time to be acknowledged must be up, or must not be
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    """
                    UPDATE deliveries
                    SET state = :state,
                        ack_deadline = NULL,
                        next_attempt_at =
                          CASE WHEN :retry THEN now() + :delayMs * interval '1 millisecond' END,
                        last_error = :error,
                        updated_at = now()
                    WHERE id = :id
                      AND state = 'AWAITING_ACK'
                      AND attempt_count = :attemptNumber
                      AND ack_token_hash = :hash
                      AND (ack_deadline < now()) = :late
                    """,
            nativeQuery = true)
    int endWait(
            UUID id,
            int attemptNumber,
            byte[] hash,
            String state,
            String error,
            boolean retry,
            long delayMs,
            boolean late);

    /**
     * Puts the deliveries back in the queue whose claim has run out: they are in flight, and the
     * time that {@link Delivery#getLockedUntil()} names is over, by the database's clock. Whoever
     * claimed such a delivery was stopped or failed before it stored a result.
     *
     * <p>Such a delivery is due at once, and it is claimed again as its next attempt. The attempt
     * that was cut off keeps its number, because the destination may have got its request. Until
     * the next attempt has a result, the delivery shows {@link #ATTEMPT_CUT_OFF} as what went
     * wrong.
     *
     * <p>Callers at the same moment, in this instance or in another one, do not wait for each
     * other, and each delivery is put back once.
     *
     * @return how many deliveries were put back
     */
    default int putBackAbandoned() {
        return putBackAbandoned(ATTEMPT_CUT_OFF);
    }

    /**
     * The statement behind {@link #putBackAbandoned()}, which is the one to call.
     *
     * <p>SKIP LOCKED passes over a delivery that another session holds right now: another caller of
     * this statement, or an attempt that stores its result late. Whatever is still abandoned after
     * that is found at the next call.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    """
                    WITH abandoned AS (
                      SELECT id
                      FROM deliveries
                      WHERE state = 'IN_FLIGHT'
                        AND locked_until < now()
                      FOR UPDATE SKIP LOCKED
                    )
                    UPDATE deliveries d
                    SET state = 'RETRYING',
                        next_attempt_at = now(),
                        locked_until = NULL,
                        last_status = NULL,
                        last_error = :error,
                        updated_at = now()
                    FROM abandoned
                    WHERE d.id = abandoned.id
                    """,
            nativeQuery = true)
    int putBackAbandoned(String error);

    /**
     * Whether the delivery exists. If it does, it cannot be deleted until the calling transaction
     * ends, so that rows which belong to it can be stored in that transaction.
     */
    default boolean lockIfPresent(UUID id) {
        return lock(id).isPresent();
    }

    /** The statement behind {@link #lockIfPresent}, which is the one to call. */
    @Query(value = "SELECT id FROM deliveries WHERE id = :id FOR KEY SHARE", nativeQuery = true)
    Optional<UUID> lock(UUID id);
}
