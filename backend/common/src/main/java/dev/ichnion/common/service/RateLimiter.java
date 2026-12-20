package dev.ichnion.common.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Fixed-window counters in PostgreSQL, shared by every instance. */
@Component
public class RateLimiter {

    private final JdbcClient jdbc;
    private final Clock clock;

    public RateLimiter(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Counts one hit and returns whether it is within the limit. */
    public boolean allow(String bucket, int limit, Duration window) {
        long seconds = window.toSeconds();
        Instant start = Instant.ofEpochSecond(clock.instant().getEpochSecond() / seconds * seconds);
        int hits = jdbc.sql("""
                INSERT INTO rate_limits (bucket, window_start, hits) VALUES (?, ?, 1)
                ON CONFLICT (bucket, window_start) DO UPDATE SET hits = rate_limits.hits + 1
                RETURNING hits""")
                .params(bucket, Timestamp.from(start)).query(Integer.class).single();
        return hits <= limit;
    }
}
