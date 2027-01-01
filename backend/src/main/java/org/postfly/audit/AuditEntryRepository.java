package org.postfly.audit;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, UUID> {

    /**
     * A page of the audit log, the newest entries first, after the place where the page before
     * ended. A value that is {@code null} limits nothing.
     *
     * <p>The limits by time, by target and by event have an index to go by: an event is the target
     * of its entries, and its deliveries are found by their event. The others read the entries that
     * those leave, the newest first, until there is a page.
     *
     * @param eventId for the entries about this event, and about its deliveries: also a refusal of
     *     a retry, which names the delivery alone
     * @param since for the entries from this moment on
     * @param until for the entries before this moment
     * @param afterTime the time of the last entry of the page before
     * @param afterId the id of that entry
     * @param limit how many entries at most
     */
    @Query(
            value =
                    """
                    SELECT a.* FROM audit_log a
                    WHERE (CAST(:actorType AS text) IS NULL OR a.actor_type = :actorType)
                      AND (CAST(:action AS text) IS NULL OR a.action = :action)
                      AND (CAST(:targetType AS text) IS NULL OR a.target_type = :targetType)
                      AND (CAST(:targetId AS uuid) IS NULL OR a.target_id = :targetId)
                      AND (CAST(:result AS text) IS NULL OR a.result = :result)
                      AND (CAST(:eventId AS uuid) IS NULL
                           OR (a.target_type = 'event' AND a.target_id = CAST(:eventId AS uuid))
                           OR (a.target_type = 'delivery'
                               AND a.target_id = ANY (ARRAY(
                                   SELECT d.id FROM deliveries d
                                   WHERE d.event_id = CAST(:eventId AS uuid)))))
                      AND (CAST(:since AS timestamptz) IS NULL OR a.at >= :since)
                      AND (CAST(:until AS timestamptz) IS NULL OR a.at < :until)
                      AND (CAST(:afterTime AS timestamptz) IS NULL
                           OR (a.at, a.id)
                              < (CAST(:afterTime AS timestamptz), CAST(:afterId AS uuid)))
                    ORDER BY a.at DESC, a.id DESC
                    LIMIT :limit
                    """,
            nativeQuery = true)
    List<AuditEntry> findPage(
            String actorType,
            String action,
            String targetType,
            UUID targetId,
            String result,
            UUID eventId,
            Instant since,
            Instant until,
            Instant afterTime,
            UUID afterId,
            int limit);

    /**
     * Deletes the oldest entries that were noted before the moment, up to the limit. An entry that
     * another transaction is deleting is left to it, so that instances that delete at the same
     * moment share the work and do not wait for each other.
     *
     * @return how many entries were deleted
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(
            value =
                    """
                    DELETE FROM audit_log WHERE id IN (
                        SELECT id FROM audit_log WHERE at < :before
                        ORDER BY at
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED)
                    """,
            nativeQuery = true)
    int deleteNotedBefore(Instant before, int limit);
}
