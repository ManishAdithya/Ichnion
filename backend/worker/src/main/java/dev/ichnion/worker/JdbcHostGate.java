package dev.ichnion.worker;

import dev.ichnion.common.net.FetchException;
import dev.ichnion.common.net.HostGate;
import java.time.Duration;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reserves request slots per host in PostgreSQL, so the spacing holds across every worker. */
@Component
class JdbcHostGate implements HostGate {

    private static final int MAX_WAIT_MS = 5_000;

    private final JdbcClient jdbc;

    JdbcHostGate(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void acquire(String host, Duration spacing) {
        // Takes the next slot if it is close enough; the WHERE clause refuses to join a long line.
        Optional<Long> wait = jdbc.sql("""
                INSERT INTO domain_slots AS s (host, next_allowed_at)
                VALUES (:host, clock_timestamp() + :spacing * interval '1 millisecond')
                ON CONFLICT (host) DO UPDATE
                SET next_allowed_at = greatest(s.next_allowed_at, clock_timestamp()) + :spacing * interval '1 millisecond'
                WHERE s.next_allowed_at <= clock_timestamp() + :maxWait * interval '1 millisecond'
                RETURNING (extract(epoch FROM next_allowed_at - clock_timestamp()) * 1000)::bigint - :spacing""")
                .param("host", host).param("spacing", spacing.toMillis()).param("maxWait", MAX_WAIT_MS)
                .query(Long.class).optional();
        if (wait.isEmpty()) {
            long millis = jdbc.sql("""
                    SELECT greatest(1000, (extract(epoch FROM next_allowed_at - clock_timestamp()) * 1000)::bigint)
                    FROM domain_slots WHERE host = ?""").param(host).query(Long.class).optional().orElse(1000L);
            throw FetchException.hostBusy(host, Duration.ofMillis(millis));
        }
        if (wait.get() > 0) {
            try {
                Thread.sleep(wait.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw FetchException.hostBusy(host, Duration.ofSeconds(1));
            }
        }
    }
}
