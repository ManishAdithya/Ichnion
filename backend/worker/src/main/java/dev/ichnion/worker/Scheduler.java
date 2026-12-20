package dev.ichnion.worker;

import dev.ichnion.common.Correlation;
import dev.ichnion.common.ScheduleCalculator;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.service.JobQueue;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns due monitors into jobs. Safe to run twice at once: rows are locked with SKIP LOCKED, the schedule moves on
 * in the same transaction that creates the job, and two unique indexes reject duplicates.
 */
@Component
class Scheduler {

    private static final Logger log = LoggerFactory.getLogger(Scheduler.class);
    private static final int BATCH = 100;

    private record Due(UUID id, Timestamp nextCheckAt, int intervalMinutes) {
    }

    private record Created(UUID jobId, String correlationId) {
    }

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final JobQueue jobs;
    private final Clock clock;

    Scheduler(JdbcClient jdbc, TransactionTemplate transaction, JobQueue jobs, Clock clock) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.jobs = jobs;
        this.clock = clock;
    }

    int scheduleDue() {
        int total = 0;
        List<Created> batch;
        do {
            batch = transaction.execute(status -> scheduleBatch());
            batch.forEach(job -> jobs.dispatch(job.jobId(), Queue.JOBS, job.correlationId()));
            total += batch.size();
        } while (batch.size() == BATCH);
        if (total > 0) {
            log.info("Scheduled {} checks", total);
        }
        return total;
    }

    private List<Created> scheduleBatch() {
        Instant now = clock.instant();
        List<Due> due = jdbc.sql("""
                SELECT id, next_check_at, interval_minutes FROM monitors
                WHERE status = 'ACTIVE' AND next_check_at <= ?
                ORDER BY next_check_at LIMIT ? FOR UPDATE SKIP LOCKED""")
                .params(Timestamp.from(now), BATCH).query(Due.class).list();
        List<Created> created = new ArrayList<>();
        for (Due monitor : due) {
            String correlationId = Correlation.newId();
            Instant slot = monitor.nextCheckAt().toInstant();
            jobs.create(monitor.id(), "SCHEDULED", slot, correlationId)
                    .ifPresent(id -> created.add(new Created(id, correlationId)));
            Instant next = ScheduleCalculator.next(slot, Duration.ofMinutes(monitor.intervalMinutes()), now);
            jdbc.sql("UPDATE monitors SET next_check_at = ? WHERE id = ?").params(Timestamp.from(next), monitor.id()).update();
        }
        return created;
    }
}
