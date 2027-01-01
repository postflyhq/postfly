package org.postfly.delivery;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface DeliveryAttemptRepository extends JpaRepository<DeliveryAttempt, UUID> {

    /** The attempts of one delivery, first attempt first. */
    @Query(
            """
            select a from DeliveryAttempt a
            where a.delivery.id = :deliveryId
            order by a.attemptNumber, a.id
            """)
    List<DeliveryAttempt> findByDeliveryId(UUID deliveryId);

    /**
     * The attempts of several deliveries in one read: those of one delivery together, first attempt
     * first.
     *
     * @param deliveryIds at least one id
     */
    @Query(
            """
            select a from DeliveryAttempt a
            where a.delivery.id in :deliveryIds
            order by a.delivery.id, a.attemptNumber, a.id
            """)
    List<DeliveryAttempt> findByDeliveryIds(Collection<UUID> deliveryIds);

    /**
     * How many attempts were made in each part of a period, by what they came to. A part without an
     * attempt has no row.
     *
     * <p>This is SQL, because JPA cannot put a moment into one of several parts of a period. It
     * reads the attempts of the period by their time, through the index {@code attempts_time},
     * which has their status too, so it costs by what was tried in the period.
     *
     * @param bounds where the parts of the period begin, the earliest first, and where the last one
     *     ends. The first part is number 1.
     * @param since the first of the bounds
     * @param until the last of them
     */
    @Query(
            value =
                    """
                    SELECT width_bucket(a.attempted_at, CAST(:bounds AS timestamptz[])) AS "part",
                           count(*) FILTER (WHERE a.status_code BETWEEN 200 AND 299)
                             AS "succeeded",
                           count(*) FILTER (WHERE a.status_code NOT BETWEEN 200 AND 299)
                             AS "otherStatus",
                           count(*) FILTER (WHERE a.status_code IS NULL) AS "noAnswer"
                    FROM delivery_attempts a
                    WHERE a.attempted_at >= :since AND a.attempted_at < :until
                    GROUP BY 1
                    """,
            nativeQuery = true)
    List<AttemptCount> countByResultInParts(Instant[] bounds, Instant since, Instant until);

    /** One attempt of a delivery, by its number. */
    @Query(
            """
            select a from DeliveryAttempt a
            where a.delivery.id = :deliveryId and a.attemptNumber = :attemptNumber
            """)
    Optional<DeliveryAttempt> findByNumber(UUID deliveryId, int attemptNumber);

    /**
     * Notes on an attempt what came of the acknowledgement that its destination was to send: that
     * it came, or that its time ran out. This is SQL, because an attempt is never changed as an
     * entity, and this is the one thing that can be added to it.
     *
     * @param status the {@link AckStatus#value()} of what came of it
     * @param message what the acknowledgement said, or {@code null}
     * @return how many attempts got the note: {@code 1}, or {@code 0} if the attempt is gone
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    """
                    UPDATE delivery_attempts
                    SET ack_status = :status,
                        ack_message = :message,
                        acked_at = now()
                    WHERE delivery_id = :deliveryId
                      AND attempt_number = :attemptNumber
                    """,
            nativeQuery = true)
    int noteAck(UUID deliveryId, int attemptNumber, String status, String message);
}
