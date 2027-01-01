package org.postfly.mcp;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface McpConfirmationRepository extends JpaRepository<McpConfirmation, UUID> {

    /**
     * @param tokenHash the SHA-256 of the token, in hexadecimal
     */
    Optional<McpConfirmation> findByTokenHash(String tokenHash);

    /**
     * Deletes the dry run of the token, so that it confirms once: of two calls with the token at
     * the same moment, one deletes it, and the other waits for that and deletes nothing.
     *
     * @return how many dry runs were deleted: one, or none if no dry run has this token (any more)
     */
    @Transactional
    @Modifying
    @Query("DELETE FROM McpConfirmation c WHERE c.tokenHash = :tokenHash")
    int deleteByTokenHash(@Param("tokenHash") String tokenHash);

    /** Deletes the dry runs that expired at this time or before. */
    @Transactional
    @Modifying
    @Query("DELETE FROM McpConfirmation c WHERE c.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
