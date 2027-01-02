package org.postfly.delivery;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.postfly.ApiGuide;
import org.postfly.TestData;
import org.postfly.connections.Connection;
import org.postfly.sources.Source;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Deliveries with their attempts, as the worker leaves them, at moments of a test's choosing: the
 * stories that a diagnosis is made of. Each delivery is of a new event of the source.
 */
final class DeliveryStories {

    /** A moment that the stories count from. */
    static final Instant T = Instant.parse("2026-03-01T14:00:00Z");

    /** An attempt as the worker stores it. */
    record Attempt(
            Instant at,
            @Nullable Integer status,
            @Nullable String error,
            @Nullable String ackStatus,
            @Nullable String headers) {}

    private final JdbcClient jdbc;
    private final TestData data;
    private final Source source;

    DeliveryStories(JdbcClient jdbc, TestData data, Source source) {
        this.jdbc = jdbc;
        this.data = data;
        this.source = source;
    }

    /** An attempt at that many seconds after {@link #T}, with the status or the words. */
    static Attempt at(int seconds, @Nullable Integer status, @Nullable String error) {
        return new Attempt(T.plusSeconds(seconds), status, error, null, null);
    }

    static Attempt at(int seconds, int status) {
        return at(seconds, status, null);
    }

    /** As {@link #stored(Connection, String, String, Attempt...)}, with the words of the last. */
    UUID stored(Connection through, String state, Attempt... attempts) {
        Attempt last = attempts.length == 0 ? null : attempts[attempts.length - 1];
        return stored(through, state, last == null ? null : last.error(), attempts);
    }

    /**
     * Stores a delivery of a new event in the state, with the attempts, as the worker leaves it:
     * changed last at its latest attempt, with the status of that one.
     *
     * @param lastError the words that the delivery keeps of its latest attempt
     */
    UUID stored(Connection through, String state, @Nullable String lastError, Attempt... attempts) {
        Attempt last = attempts.length == 0 ? null : attempts[attempts.length - 1];
        Instant changed = last == null ? T : last.at();
        UUID id =
                jdbc.sql(
                                """
                                INSERT INTO deliveries
                                  (event_id, connection_id, destination_id, state, attempt_count,
                                   next_attempt_at, last_status, last_error, created_at,
                                   updated_at)
                                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                                RETURNING id
                                """)
                        .params(
                                data.event(source).getId(),
                                through.getId(),
                                through.getDestination().getId(),
                                state,
                                attempts.length,
                                state.equals("PENDING") || state.equals("RETRYING")
                                        ? changed.plusSeconds(600).atOffset(ZoneOffset.UTC)
                                        : null,
                                last == null ? null : last.status(),
                                lastError,
                                (attempts.length == 0 ? T : attempts[0].at())
                                        .minusSeconds(1)
                                        .atOffset(ZoneOffset.UTC),
                                changed.atOffset(ZoneOffset.UTC))
                        .query(UUID.class)
                        .single();
        for (int number = 1; number <= attempts.length; number++) {
            Attempt attempt = attempts[number - 1];
            jdbc.sql(
                            """
                            INSERT INTO delivery_attempts
                              (delivery_id, attempt_number, attempted_at, status_code,
                               duration_ms, response_headers, error, ack_status, acked_at)
                            VALUES (?, ?, ?, ?, 12, ? ::jsonb, ?, ?, ?)
                            """)
                    .params(
                            id,
                            number,
                            attempt.at().atOffset(ZoneOffset.UTC),
                            attempt.status(),
                            attempt.headers(),
                            attempt.error(),
                            attempt.ackStatus(),
                            attempt.ackStatus() == null
                                    ? null
                                    : attempt.at().plusSeconds(5).atOffset(ZoneOffset.UTC))
                    .update();
        }
        return id;
    }

    /**
     * Stores a delivery that repeats another one, as a retry leaves it before it is sent.
     *
     * @return the id of the new delivery
     */
    UUID retryOf(UUID deliveryId) {
        return jdbc.sql(
                        """
                        INSERT INTO deliveries
                          (event_id, connection_id, destination_id, state, origin, replay_of,
                           next_attempt_at)
                        SELECT event_id, connection_id, destination_id, 'PENDING', 'manual_retry',
                               id, now()
                        FROM deliveries WHERE id = ?
                        RETURNING id
                        """)
                .param(deliveryId)
                .query(UUID.class)
                .single();
    }

    /** The guide to deliveries, which is there in a checkout of the repository. */
    static ApiGuide guideToDeliveries() {
        Path file = Path.of("..", "docs", "deliveries.md");
        assumeTrue(Files.exists(file), "docs/deliveries.md is not next to the backend folder");
        try {
            return ApiGuide.of(Files.readString(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
