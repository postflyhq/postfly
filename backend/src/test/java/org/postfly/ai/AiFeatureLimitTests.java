package org.postfly.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** How often a feature may ask the model: 20 times a minute, in bursts too, back at that pace. */
class AiFeatureLimitTests {

    private final MovingClock clock = new MovingClock(Instant.parse("2027-01-01T12:00:00Z"));
    private final AiFeatureLimit limit = new AiFeatureLimit(clock);

    @Test
    void featureMayAsk20TimesAtOnceAndNotOnceMore() {
        for (int request = 1; request <= 20; request++) {
            assertThat(limit.take(AiFeature.TEST)).as("request %d", request).isTrue();
        }

        assertThat(limit.take(AiFeature.TEST)).isFalse();
        assertThat(limit.take(AiFeature.TEST)).isFalse();
    }

    @Test
    void requestsComeBackOneInThreeSeconds() {
        useUp();

        clock.move(Duration.ofMillis(2_999));
        assertThat(limit.take(AiFeature.TEST)).isFalse();
        clock.move(Duration.ofMillis(1));
        assertThat(limit.take(AiFeature.TEST)).isTrue();
        assertThat(limit.take(AiFeature.TEST)).isFalse();

        clock.move(Duration.ofSeconds(30));
        for (int request = 1; request <= 10; request++) {
            assertThat(limit.take(AiFeature.TEST)).as("request %d", request).isTrue();
        }
        assertThat(limit.take(AiFeature.TEST)).isFalse();
    }

    @Test
    void featureThatWasLeftAloneHasNoMoreThan20Again() {
        useUp();

        clock.move(Duration.ofHours(1));

        for (int request = 1; request <= 20; request++) {
            assertThat(limit.take(AiFeature.TEST)).as("request %d", request).isTrue();
        }
        assertThat(limit.take(AiFeature.TEST)).isFalse();
    }

    @Test
    void waitIsUntilTheNextRequestComesBack() {
        assertThat(limit.untilNext(AiFeature.TEST)).isEqualTo(Duration.ofSeconds(1));
        useUp();

        assertThat(limit.untilNext(AiFeature.TEST)).isEqualTo(Duration.ofSeconds(3));
        clock.move(Duration.ofMillis(1_500));
        assertThat(limit.untilNext(AiFeature.TEST)).isEqualTo(Duration.ofSeconds(2));
        clock.move(Duration.ofMillis(1_500));
        assertThat(limit.untilNext(AiFeature.TEST)).isEqualTo(Duration.ofSeconds(1));
    }

    private void useUp() {
        while (limit.take(AiFeature.TEST)) {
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
