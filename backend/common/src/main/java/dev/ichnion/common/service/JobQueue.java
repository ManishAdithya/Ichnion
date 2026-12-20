package dev.ichnion.common.service;

import dev.ichnion.common.aws.MessageQueue;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.aws.MessageQueue.Type;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Creates monitoring jobs. A job is a row first and a message second, so a crash in between loses nothing: the
 * worker's sweeper sends any row that was left PENDING.
 */
@Component
public class JobQueue {

    private static final Logger log = LoggerFactory.getLogger(JobQueue.class);

    private final JdbcClient jdbc;
    private final MessageQueue queue;

    public JobQueue(JdbcClient jdbc, MessageQueue queue) {
        this.jdbc = jdbc;
        this.queue = queue;
    }

    /** Empty when the monitor already has a job in flight or this slot was already scheduled. */
    public Optional<UUID> create(UUID monitorId, String trigger, Instant scheduledFor, String correlationId) {
        return jdbc.sql("""
                INSERT INTO monitoring_jobs (id, monitor_id, trigger_type, scheduled_for, correlation_id)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING RETURNING id""")
                .params(UUID.randomUUID(), monitorId, trigger, Timestamp.from(scheduledFor), correlationId)
                .query(UUID.class).optional();
    }

    /** Call after the transaction that created the job has committed. */
    public void dispatch(UUID jobId, Queue target, String correlationId) {
        try {
            queue.send(target, Type.CHECK, jobId, correlationId, Duration.ZERO);
            jdbc.sql("UPDATE monitoring_jobs SET status = 'QUEUED', updated_at = now() WHERE id = ? AND status = 'PENDING'")
                    .param(jobId).update();
        } catch (RuntimeException e) {
            log.warn("Could not queue job {}; the sweeper will retry it", jobId, e);
        }
    }
}
