package dev.ichnion.worker;

import dev.ichnion.common.Correlation;
import dev.ichnion.common.aws.MessageQueue;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.aws.MessageQueue.Type;
import dev.ichnion.common.service.SnapshotStore;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Repairs interrupted work and removes expired data. Runs on every tick; each statement is safe to repeat. */
@Component
class Housekeeping {

    private static final Logger log = LoggerFactory.getLogger(Housekeeping.class);

    private record Ref(UUID id, String correlationId) {
    }

    private final JdbcClient jdbc;
    private final MessageQueue queue;
    private final CheckProcessor checks;
    private final SnapshotStore store;

    Housekeeping(JdbcClient jdbc, MessageQueue queue, CheckProcessor checks, SnapshotStore store) {
        this.jdbc = jdbc;
        this.queue = queue;
        this.checks = checks;
        this.store = store;
    }

    /** Resends whatever was committed but never announced. Duplicates are fine because the handlers are idempotent. */
    void sweep() {
        List<Ref> jobs = jdbc.sql("""
                UPDATE monitoring_jobs SET updated_at = now(),
                    status = CASE WHEN status = 'PENDING' THEN 'QUEUED' ELSE status END
                WHERE id IN (
                    SELECT id FROM monitoring_jobs
                    WHERE (status = 'PENDING' AND updated_at < now() - interval '1 minute')
                       OR (status IN ('QUEUED', 'RETRY') AND updated_at < now() - interval '30 minutes')
                       OR (status = 'RUNNING' AND lease_until < now() - interval '10 minutes')
                    ORDER BY updated_at LIMIT 200 FOR UPDATE SKIP LOCKED)
                RETURNING id, correlation_id""").query(Ref.class).list();
        jobs.forEach(j -> queue.send(Queue.JOBS, Type.CHECK, j.id(), j.correlationId(), Duration.ZERO));

        List<Ref> changes = jdbc.sql("""
                SELECT id, correlation_id FROM changes
                WHERE event_published_at IS NULL AND created_at < now() - interval '1 minute' LIMIT 200""").query(Ref.class).list();
        changes.forEach(c -> checks.announce(c.id(), c.correlationId()));

        // The outcome of a send that never reported back is unknown, and a second copy is worse than none.
        jdbc.sql("""
                UPDATE email_deliveries SET status = 'UNKNOWN', updated_at = now()
                WHERE status = 'SENDING' AND updated_at < now() - interval '15 minutes'""").update();
        List<UUID> emails = jdbc.sql("""
                SELECT id FROM email_deliveries
                WHERE status = 'PENDING' AND next_attempt_at < now() ORDER BY next_attempt_at LIMIT 200""").query(UUID.class).list();
        emails.forEach(id -> queue.send(Queue.EVENTS, Type.EMAIL, id, Correlation.current(), Duration.ZERO));

        if (!jobs.isEmpty() || !changes.isEmpty()) {
            log.warn("Recovered {} jobs and {} change events", jobs.size(), changes.size());
        }
    }

    void cleanUp() {
        // The newest snapshot always stays: without it the next check would have nothing to compare with.
        int expired = jdbc.sql("""
                DELETE FROM snapshots WHERE id IN (
                    SELECT s.id FROM snapshots s JOIN monitors m ON m.id = s.monitor_id JOIN users u ON u.id = m.user_id
                    WHERE s.last_seen_at < now() - u.retention_days * interval '1 day'
                      AND s.captured_at < (SELECT max(l.captured_at) FROM snapshots l WHERE l.monitor_id = s.monitor_id)
                    LIMIT 1000)""").update();
        for (String statement : List.of(
                "DELETE FROM sessions WHERE expires_at < now()",
                "DELETE FROM email_verification_tokens WHERE expires_at < now() - interval '1 day'",
                "DELETE FROM password_reset_tokens WHERE expires_at < now() - interval '1 day'",
                "DELETE FROM preview_requests WHERE created_at < now() - interval '1 day'",
                "DELETE FROM rate_limits WHERE window_start < now() - interval '1 day'",
                "DELETE FROM domain_slots WHERE next_allowed_at < now() - interval '1 day'",
                "DELETE FROM audit_logs WHERE created_at < now() - interval '400 days'",
                "DELETE FROM monitoring_jobs WHERE id IN (SELECT id FROM monitoring_jobs "
                        + "WHERE status IN ('SUCCEEDED', 'FAILED') AND created_at < now() - interval '90 days' LIMIT 5000)")) {
            jdbc.sql(statement).update();
        }

        List<String> keys = jdbc.sql("SELECT object_key FROM storage_deletions ORDER BY created_at LIMIT 1000").query(String.class).list();
        if (!keys.isEmpty()) {
            List<String> gone = store.delete(keys);
            if (!gone.isEmpty()) {
                jdbc.sql("DELETE FROM storage_deletions WHERE object_key IN (:keys)").param("keys", gone).update();
            }
        }
        if (expired > 0) {
            log.info("Removed {} snapshots past their retention period", expired);
        }
    }
}
