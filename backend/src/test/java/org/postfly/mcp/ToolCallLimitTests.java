package org.postfly.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** How many tools a key may call: 120 a minute, in bursts too, coming back at the same pace. */
class ToolCallLimitTests {

    private static final UUID KEY = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000a1");
    private static final UUID OTHER_KEY = UUID.fromString("0193a6b2-7c1e-7000-8000-0000000000a2");

    private final MovingClock clock = new MovingClock(Instant.parse("2026-03-01T12:00:00Z"));
    private final ToolCallLimit limit = new ToolCallLimit(clock);

    @Test
    void keyMayCall120ToolsAtOnceAndNotOneMore() {
        for (int call = 1; call <= 120; call++) {
            assertThat(limit.take(KEY)).as("call %d", call).isTrue();
        }

        assertThat(limit.take(KEY)).isFalse();
        assertThat(limit.take(KEY)).isFalse();
    }

    @Test
    void callsComeBackAtTwoASecond() {
        useUp(KEY);

        clock.move(Duration.ofMillis(499));
        assertThat(limit.take(KEY)).isFalse();
        clock.move(Duration.ofMillis(1));
        assertThat(limit.take(KEY)).isTrue();
        assertThat(limit.take(KEY)).isFalse();

        clock.move(Duration.ofSeconds(30));
        for (int call = 1; call <= 60; call++) {
            assertThat(limit.take(KEY)).as("call %d", call).isTrue();
        }
        assertThat(limit.take(KEY)).isFalse();
    }

    @Test
    void keyThatWasLeftAloneForAMinuteHasAllItsCallsAgain() {
        useUp(KEY);

        clock.move(Duration.ofMinutes(5));

        for (int call = 1; call <= 120; call++) {
            assertThat(limit.take(KEY)).as("call %d", call).isTrue();
        }
        assertThat(limit.take(KEY)).isFalse();
    }

    @Test
    void eachKeyHasItsOwnCalls() {
        useUp(KEY);

        assertThat(limit.take(OTHER_KEY)).isTrue();
    }

    @Test
    void waitIsUntilTheNextCallComesBackAndAtLeastASecond() {
        useUp(KEY);

        assertThat(limit.untilNext(KEY)).isEqualTo(Duration.ofSeconds(1));
        assertThat(limit.untilNext(OTHER_KEY)).isEqualTo(Duration.ofSeconds(1));
    }

    private void useUp(UUID key) {
        while (limit.take(key)) {
            // Until the bucket is empty.
        }
    }

    /** A clock that a test moves on. */
    private static final class MovingClock extends Clock {

        private Instant now;

        MovingClock(Instant now) {
            this.now = now;
        }

        void move(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
