package dev.ichnion.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ScheduleCalculatorTest {

    private static final Instant DUE = Instant.parse("2026-01-01T10:00:00Z");
    private static final Duration HOUR = Duration.ofHours(1);

    @Test
    void keepsTheRhythmWhenATickRunsLate() {
        assertThat(ScheduleCalculator.next(DUE, HOUR, DUE)).isEqualTo("2026-01-01T11:00:00Z");
        assertThat(ScheduleCalculator.next(DUE, HOUR, DUE.plusSeconds(240))).isEqualTo("2026-01-01T11:00:00Z");
    }

    @Test
    void skipsMissedRunsAfterDowntime() {
        assertThat(ScheduleCalculator.next(DUE, HOUR, DUE.plus(Duration.ofMinutes(200)))).isEqualTo("2026-01-01T14:00:00Z");
    }

    @Test
    void isAlwaysInTheFuture() {
        assertThat(ScheduleCalculator.next(DUE, HOUR, DUE.plus(HOUR))).isEqualTo("2026-01-01T12:00:00Z");
        assertThat(ScheduleCalculator.next(DUE, HOUR, DUE.minusSeconds(5))).isEqualTo(DUE);
    }
}
