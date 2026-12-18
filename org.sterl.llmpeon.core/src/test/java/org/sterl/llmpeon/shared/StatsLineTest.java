package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Locale;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

class StatsLineTest {
    private CallStats stats() {
        var clock = new CallStatsTest.MutableClock();
        clock.advance(Duration.ofMinutes(59));
        var stats = new CallStats(clock);
        clock.advance(Duration.ofSeconds(208));
        stats.stop();
        clock.advance(Duration.ofMinutes(10));
        return stats;
    }

    @Test
    void devAssignmentLineMatchesTheSpec() {
        var line = StatsLine.of("Dev", false, stats(), 45000, false, OptionalInt.of(22),
                new TokenStats(1200000, 30000, 900000, 0), 2, Locale.GERMANY);
        assertThat(line).isEqualTo("Dev done 15:34 · 3m 28s · context 45k (22%) · ↑ 1,2M (cached 900k) · ↓ 30k · 2 compacts");
    }

    @Test
    void estimatedContextIsMarked() {
        assertThat(StatsLine.of("Search", false, stats(), 45000, true, OptionalInt.of(22),
                new TokenStats(), 0, Locale.US))
                .isEqualTo("Search done 15:34 · 3m 28s · context ~45k (22%) · ↑ 0k · ↓ 0k");
    }

    @Test
    void unknownWindowOmitsPercentAndFailureKeepsStats() {
        assertThat(StatsLine.of("Plan", true, stats(), 45000, false, OptionalInt.empty(),
                new TokenStats(1200000, 30000, 0, 0), 0, Locale.US))
                .isEqualTo("Plan failed 15:34 · 3m 28s · context 45k · ↑ 1.2M · ↓ 30k");
    }

    @Test
    void percentOfIsEmptyWithoutWindow() {
        assertThat(StatsLine.percentOf(44000, 0)).isEmpty();
        assertThat(StatsLine.percentOf(44000, -1)).isEmpty();
        assertThat(StatsLine.percentOf(44000, 200000)).hasValue(22);
    }
}
