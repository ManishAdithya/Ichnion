package dev.ichnion.worker;

import dev.ichnion.common.model.Enums.JobOutcome;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** State changes of one job. Every write after a claim checks the claim number, so a stale worker changes nothing. */
@Component
class JobStore {

    /** Shorter than the queue's visibility timeout, so a redelivered message finds the lease expired. */
    private static final int LEASE_SECONDS = 300;

    record Claim(UUID id, UUID monitorId, String triggerType, int attempts, int claims, String correlationId) {
    }

    private final JdbcClient jdbc;

    JobStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Empty when the job is finished, gone, or being worked on by someone else. */
    Optional<Claim> claim(UUID jobId) {
        return jdbc.sql("""
                UPDATE monitoring_jobs
                SET status = 'RUNNING', attempts = attempts + 1, claims = claims + 1,
                    lease_until = now() + ? * interval '1 second',
                    started_at = coalesce(started_at, now()), updated_at = now()
                WHERE id = ? AND (status IN ('PENDING', 'QUEUED', 'RETRY') OR (status = 'RUNNING' AND lease_until < now()))
                RETURNING id, monitor_id, trigger_type, attempts, claims, correlation_id""")
                .params(LEASE_SECONDS, jobId).query(Claim.class).optional();
    }

    /** Returns false when another worker took the job over, in which case nothing may be saved. */
    boolean succeed(Claim claim, JobOutcome outcome, Duration fetch, Duration detect) {
        return jdbc.sql("""
                UPDATE monitoring_jobs SET status = 'SUCCEEDED', outcome = ?, fetch_ms = ?, detect_ms = ?,
                    error_code = NULL, error_message = NULL, lease_until = NULL, finished_at = now(), updated_at = now()
                WHERE id = ? AND claims = ? AND status = 'RUNNING'""")
                .params(outcome.name(), (int) fetch.toMillis(), (int) detect.toMillis(), claim.id(), claim.claims())
                .update() == 1;
    }

    boolean fail(Claim claim, String code, String message) {
        return jdbc.sql("""
                UPDATE monitoring_jobs SET status = 'FAILED', error_code = ?, error_message = left(?, 500),
                    lease_until = NULL, finished_at = now(), updated_at = now()
                WHERE id = ? AND claims = ? AND status = 'RUNNING'""")
                .params(code, message, claim.id(), claim.claims()).update() == 1;
    }

    /** @param countAttempt false when the job only waited its turn and never reached the site */
    boolean retryLater(Claim claim, String code, String message, boolean countAttempt) {
        return jdbc.sql("""
                UPDATE monitoring_jobs SET status = 'RETRY', error_code = ?, error_message = left(?, 500),
                    attempts = attempts - ?, lease_until = NULL, updated_at = now()
                WHERE id = ? AND claims = ? AND status = 'RUNNING'""")
                .params(code, message, countAttempt ? 0 : 1, claim.id(), claim.claims()).update() == 1;
    }

    boolean exists(UUID jobId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM monitoring_jobs WHERE id = ?)").param(jobId).query(Boolean.class).single();
    }
}
