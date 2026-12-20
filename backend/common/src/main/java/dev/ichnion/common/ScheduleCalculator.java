package dev.ichnion.common;

import java.time.Duration;
import java.time.Instant;

public final class ScheduleCalculator {

    private ScheduleCalculator() {
    }

    /**
     * The next run after now that keeps the monitor's rhythm. Runs missed while the system was down are skipped
     * rather than replayed, because checking a page several times in a row cannot recover its past.
     */
    public static Instant next(Instant previousDue, Duration interval, Instant now) {
        if (previousDue.isAfter(now)) {
            return previousDue;
        }
        long step = interval.toSeconds();
        long missed = Duration.between(previousDue, now).toSeconds() / step;
        return previousDue.plusSeconds(step * (missed + 1));
    }
}
