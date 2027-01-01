package org.postfly.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class AckLimitTests {

    private static final String ADDRESS = "203.0.113.9";

    private final MovingClock clock = new MovingClock(Instant.parse("2026-03-01T12:00:00Z"));
    private final AckLimit limit = new AckLimit(clock);

    @Test
    void addressMaySend600AtOnceAndNotOneMore() {
        useUp(ADDRESS);

        assertThat(limit.take(ADDRESS)).isFalse();
    }

    @Test
    void acknowledgementsComeBackAtTenASecond() {
        useUp(ADDRESS);

        clock.move(Duration.ofMillis(99));
        assertThat(limit.take(ADDRESS)).isFalse();
        clock.move(Duration.ofMillis(1));
        assertThat(limit.take(ADDRESS)).isTrue();
        assertThat(limit.take(ADDRESS)).isFalse();
    }

    @Test
    void addressThatWasLeftAloneForAMinuteHasAllItsAcknowledgementsAgain() {
        useUp(ADDRESS);

        clock.move(Duration.ofMinutes(1));

        useUp(ADDRESS);
        assertThat(limit.take(ADDRESS)).isFalse();
    }

    @Test
    void eachAddressHasItsOwn() {
        useUp(ADDRESS);

        assertThat(limit.take("203.0.113.10")).isTrue();
    }

    @Test
    void addressesOfOneIpv6NetworkShareTheirs() {
        useUp("2001:db8:1:2::1");

        assertThat(limit.take("2001:db8:1:2:ffff::9")).isFalse();
        assertThat(limit.take("2001:db8:1:3::1")).isTrue();
    }

    @Test
    void addressesThatFindNoPlaceShareOneMore() {
        for (int i = 0; i < AckLimit.MOST_BUCKETS; i++) {
            assertThat(limit.take("10.%d.%d.%d".formatted(i >> 16, (i >> 8) & 255, i & 255)))
                    .isTrue();
        }

        useUp("192.0.2.1");

        assertThat(limit.take("192.0.2.2")).as("shares with the one before").isFalse();
        assertThat(limit.take("10.0.0.1")).as("has a place of its own").isTrue();
    }

    @Test
    void waitIsUntilTheNextComesBackAndAtLeastASecond() {
        assertThat(limit.secondsUntilNext(ADDRESS)).isEqualTo(1);
        useUp(ADDRESS);

        assertThat(limit.secondsUntilNext(ADDRESS)).isEqualTo(1);
    }

    private void useUp(String address) {
        for (int i = 0; i < AckLimit.A_MINUTE; i++) {
            assertThat(limit.take(address)).as("acknowledgement %d", i + 1).isTrue();
        }
    }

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
