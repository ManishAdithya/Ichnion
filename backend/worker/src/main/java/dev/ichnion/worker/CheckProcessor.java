package dev.ichnion.worker;

import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.aws.MessageQueue;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.aws.MessageQueue.Type;
import dev.ichnion.common.service.SnapshotStore;
import dev.ichnion.common.engine.ChangeDetector;
import dev.ichnion.common.engine.ContentExtractor;
import dev.ichnion.common.engine.DetectedChange;
import dev.ichnion.common.engine.ExtractedContent;
import dev.ichnion.common.engine.JobFieldExtractor;
import dev.ichnion.common.model.Change;
import dev.ichnion.common.model.Enums.JobOutcome;
import dev.ichnion.common.model.Enums.MonitorKind;
import dev.ichnion.common.model.Enums.MonitorStatus;
import dev.ichnion.common.model.Monitor;
import dev.ichnion.common.model.Repositories.Changes;
import dev.ichnion.common.model.Repositories.Monitors;
import dev.ichnion.common.model.Repositories.Snapshots;
import dev.ichnion.common.model.Snapshot;
import dev.ichnion.common.net.FetchException;
import dev.ichnion.common.net.FetchException.Code;
import dev.ichnion.worker.JobStore.Claim;
import dev.ichnion.worker.PageReader.Read;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs one monitoring job: claim, fetch, extract, compare, store, announce.
 *
 * <p>Running the same job twice has the effect of running it once. Object keys derive from the job id, so uploads
 * overwrite; rows are written in a single transaction that first proves this worker still owns the claim.
 */
@Component
class CheckProcessor {

    private static final Logger log = LoggerFactory.getLogger(CheckProcessor.class);

    private final JobStore jobs;
    private final Monitors monitors;
    private final Snapshots snapshots;
    private final Changes changes;
    private final PageReader reader;
    private final ChangeDetector detector;
    private final SnapshotStore store;
    private final MessageQueue queue;
    private final Notifier notifier;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final IchnionProperties.Worker settings;
    private final MeterRegistry metrics;
    private final Timer detectionTimer;
    private final Clock clock;
    private final JobFieldExtractor jobFields = new JobFieldExtractor();

    CheckProcessor(JobStore jobs, Monitors monitors, Snapshots snapshots, Changes changes, PageReader reader,
                   ChangeDetector detector, SnapshotStore store, MessageQueue queue, Notifier notifier, JdbcClient jdbc,
                   TransactionTemplate transaction, IchnionProperties properties, MeterRegistry metrics, Clock clock) {
        this.jobs = jobs;
        this.monitors = monitors;
        this.snapshots = snapshots;
        this.changes = changes;
        this.reader = reader;
        this.detector = detector;
        this.store = store;
        this.queue = queue;
        this.notifier = notifier;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.settings = properties.worker();
        this.metrics = metrics;
        this.detectionTimer = metrics.timer("ichnion.detection.duration");
        this.clock = clock;
    }

    void process(UUID jobId, Queue source) {
        Claim claim = jobs.claim(jobId).orElse(null);
        if (claim == null) {
            log.info("Job {} needs no work; ignoring a repeated message", jobId);
            return;
        }
        Monitor monitor = monitors.findById(claim.monitorId()).orElse(null);
        if (monitor == null) {
            return;
        }
        if (monitor.getStatus() != MonitorStatus.ACTIVE && claim.triggerType().equals("SCHEDULED")) {
            jobs.fail(claim, "MONITOR_PAUSED", "The monitor was paused before this check ran");
            return;
        }
        if (claim.attempts() > settings.maxAttempts()) {
            // Only reached when earlier attempts died without reporting, for example by exhausting memory.
            fail(claim, monitor, "ABANDONED", "The check did not finish after several attempts");
            return;
        }
        try {
            save(claim, monitor, reader.read(monitor.getUrl(), monitor.getCssSelector(), monitor.isRenderJs()));
        } catch (FetchException e) {
            handleFailure(claim, monitor, e, source);
        }
    }

    private void save(Claim claim, Monitor monitor, Read read) {
        Snapshot previous = snapshots.findFirstByMonitorIdOrderByCapturedAtDesc(monitor.getId()).orElse(null);
        ExtractedContent content = read.content();
        // A new selector, URL or set of extraction rules changes the text without the page changing. Start afresh.
        boolean comparable = previous != null && previous.getExtraction().version() == ContentExtractor.VERSION
                && previous.getExtraction().config().equals(monitor.extractionConfig());
        if (comparable && previous.getContentHash().equals(content.contentHash())) {
            saveUnchanged(claim, monitor, previous, read);
            return;
        }

        DetectedChange detected = null;
        Duration detectTime = Duration.ZERO;
        byte[] previousText = comparable ? store.find(previous.getTextObjectKey()).orElse(null) : null;
        if (comparable && previousText == null) {
            log.warn("Snapshot {} has no stored text; starting a new baseline", previous.getId());
        }
        if (previousText != null) {
            long start = System.nanoTime();
            List<String> before = new String(previousText, StandardCharsets.UTF_8).lines().toList();
            detected = detector.detect(before, previous.getExtraction().structure(), content, monitor.detectionSettings());
            detectTime = Duration.ofNanos(System.nanoTime() - start);
            detectionTimer.record(detectTime);
        }

        Snapshot snapshot = snapshot(claim, monitor, read);
        store.put(snapshot.getTextObjectKey(), content.text().getBytes(StandardCharsets.UTF_8));
        store.put(snapshot.getSourceObjectKey(), read.page().body());
        Change change = detected == null ? null : change(claim, monitor, previous, snapshot, detected);

        if (!saveNewVersion(claim, snapshot, change, read.fetchTime(), detectTime)) {
            discardIfOrphaned(claim, snapshot);
            return;
        }
        count(change == null ? "baseline" : "changed");
        if (change != null) {
            log.info("Change {} detected on monitor {}: {} (score {})", change.getId(), monitor.getId(),
                    change.getCategory(), change.getScore());
            announce(change.getId(), claim.correlationId());
        }
    }

    private void saveUnchanged(Claim claim, Monitor monitor, Snapshot previous, Read read) {
        transaction.executeWithoutResult(tx -> {
            if (jobs.succeed(claim, JobOutcome.UNCHANGED, read.fetchTime(), Duration.ZERO)) {
                jdbc.sql("UPDATE snapshots SET last_seen_at = ? WHERE id = ?")
                        .params(Timestamp.from(clock.instant()), previous.getId()).update();
                recordSuccess(monitor.getId());
                count("unchanged");
            }
        });
    }

    private boolean saveNewVersion(Claim claim, Snapshot snapshot, Change change, Duration fetchTime, Duration detectTime) {
        JobOutcome outcome = change == null ? JobOutcome.BASELINE : JobOutcome.CHANGED;
        try {
            return Boolean.TRUE.equals(transaction.execute(tx -> {
                if (!jobs.succeed(claim, outcome, fetchTime, detectTime)) {
                    return false;
                }
                snapshots.saveAndFlush(snapshot);
                if (change != null) {
                    change.setRepeated(isRepeat(change));
                    changes.saveAndFlush(change);
                }
                recordSuccess(snapshot.getMonitorId());
                return true;
            }));
        } catch (DataIntegrityViolationException e) {
            if (jobs.exists(claim.id())) {
                throw e;
            }
            return false;
        }
    }

    /** Publishes the change event. If this fails the row keeps a null event_published_at and the sweeper retries. */
    void announce(UUID changeId, String correlationId) {
        try {
            queue.send(Queue.EVENTS, Type.CHANGE, changeId, correlationId, Duration.ZERO);
            jdbc.sql("UPDATE changes SET event_published_at = now() WHERE id = ?").param(changeId).update();
        } catch (RuntimeException e) {
            log.warn("Could not publish change {}; the sweeper will retry it", changeId, e);
        }
    }

    private void handleFailure(Claim claim, Monitor monitor, FetchException e, Queue source) {
        boolean waiting = e.code() == Code.HOST_BUSY;
        if (!waiting && (!e.retryable() || claim.attempts() >= settings.maxAttempts())) {
            fail(claim, monitor, e.code().name(), e.getMessage());
            return;
        }
        Duration delay = waiting
                ? e.retryAfter().plusMillis(ThreadLocalRandom.current().nextLong(2000))
                : backoff(settings.retryBase(), claim.attempts(), ThreadLocalRandom.current().nextDouble());
        if (jobs.retryLater(claim, e.code().name(), e.getMessage(), !waiting)) {
            log.info("Job {} will retry in {}s: {}", claim.id(), delay.toSeconds(), e.code());
            count("retry");
            queue.send(source, Type.CHECK, claim.id(), claim.correlationId(), delay);
        }
    }

    /** Exponential, with up to 50% added at random so failures that start together do not retry together. */
    static Duration backoff(Duration base, int attempt, double random) {
        long exponential = base.toMillis() << Math.min(attempt - 1, 10);
        return Duration.ofMillis((long) (exponential * (1 + random / 2)));
    }

    private void fail(Claim claim, Monitor monitor, String code, String message) {
        log.info("Job {} failed: {}", claim.id(), code);
        transaction.executeWithoutResult(tx -> {
            if (!jobs.fail(claim, code, message)) {
                return;
            }
            count("failed");
            boolean suspended = jdbc.sql("""
                    UPDATE monitors SET consecutive_failures = consecutive_failures + 1, last_checked_at = now(),
                        last_error_code = :code, last_error_message = left(:message, 500), updated_at = now(),
                        status = CASE WHEN status = 'ACTIVE' AND consecutive_failures + 1 >= :limit THEN 'SUSPENDED' ELSE status END
                    WHERE id = :id RETURNING status = 'SUSPENDED' AND consecutive_failures = :limit""")
                    .param("code", code).param("message", message).param("limit", settings.suspendAfterFailures())
                    .param("id", monitor.getId()).query(Boolean.class).optional().orElse(false);
            if (suspended) {
                notifier.monitorSuspended(monitor, claim.id(), message);
            }
        });
    }

    private void recordSuccess(UUID monitorId) {
        jdbc.sql("""
                UPDATE monitors SET last_checked_at = now(), last_success_at = now(), consecutive_failures = 0,
                    last_error_code = NULL, last_error_message = NULL, updated_at = now() WHERE id = ?""")
                .param(monitorId).update();
    }

    /** A page that flips between two versions produces the same change again and again. Report it once a week. */
    private boolean isRepeat(Change change) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM changes WHERE monitor_id = ? AND previous_hash = ? AND current_hash = ?
                               AND detected_at > now() - interval '7 days')""")
                .params(change.getMonitorId(), change.getPreviousHash(), change.getCurrentHash())
                .query(Boolean.class).single();
    }

    /** If the monitor was deleted while we worked, nothing will ever point at the uploaded objects. */
    private void discardIfOrphaned(Claim claim, Snapshot snapshot) {
        if (!jobs.exists(claim.id())) {
            jdbc.sql("INSERT INTO storage_deletions (object_key) VALUES (?), (?) ON CONFLICT DO NOTHING")
                    .params(snapshot.getTextObjectKey(), snapshot.getSourceObjectKey()).update();
        }
    }

    private Snapshot snapshot(Claim claim, Monitor monitor, Read read) {
        ExtractedContent content = read.content();
        Instant now = clock.instant();
        String prefix = "snapshots/" + monitor.getId() + "/" + claim.id() + "/";
        Snapshot snapshot = new Snapshot();
        snapshot.setMonitorId(monitor.getId());
        snapshot.setJobId(claim.id());
        snapshot.setContentHash(content.contentHash());
        snapshot.setStructureHash(content.structureHash());
        snapshot.setTextObjectKey(prefix + "content.txt.gz");
        snapshot.setSourceObjectKey(prefix + "source.html.gz");
        snapshot.setFinalUrl(read.page().finalUrl().toString());
        snapshot.setHttpStatus(read.page().status());
        snapshot.setContentType(truncate(read.page().contentType(), 120));
        snapshot.setPageTitle(truncate(content.title(), 300));
        snapshot.setByteSize(read.page().body().length);
        snapshot.setLineCount(content.lines().size());
        snapshot.setExtraction(new Snapshot.Extraction(ContentExtractor.VERSION, monitor.extractionConfig(), content.structure(),
                monitor.getKind() == MonitorKind.JOB ? jobFields.extract(content.lines()) : Map.of(), content.truncated()));
        snapshot.setCapturedAt(now);
        snapshot.setLastSeenAt(now);
        return snapshot;
    }

    private static Change change(Claim claim, Monitor monitor, Snapshot previous, Snapshot current, DetectedChange detected) {
        Change change = new Change();
        change.setMonitorId(monitor.getId());
        change.setPreviousSnapshotId(previous.getId());
        change.setSnapshotId(current.getId());
        change.setPreviousHash(previous.getContentHash());
        change.setCurrentHash(current.getContentHash());
        change.setPreviousSeenAt(previous.getLastSeenAt());
        change.setCategory(detected.category());
        change.setHeadline(truncate(detected.headline(), 200));
        change.setOldValue(truncate(detected.oldValue(), 500));
        change.setNewValue(truncate(detected.newValue(), 500));
        change.setSegments(detected.segments());
        change.setObservations(detected.observations());
        change.setStructureDelta(detected.structureDelta());
        change.setScore(detected.relevance().score());
        change.setScoreBreakdown(detected.relevance());
        change.setSignificant(detected.relevance().significant());
        change.setCorrelationId(claim.correlationId());
        change.setDetectedAt(current.getCapturedAt());
        return change;
    }

    private void count(String result) {
        metrics.counter("ichnion.jobs", "result", result.toLowerCase(Locale.ROOT)).increment();
    }

    static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
