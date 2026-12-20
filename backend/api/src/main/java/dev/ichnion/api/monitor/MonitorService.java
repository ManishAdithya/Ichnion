package dev.ichnion.api.monitor;

import dev.ichnion.api.security.Guard;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.Correlation;
import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.engine.ContentExtractor;
import dev.ichnion.common.model.Enums.MonitorStatus;
import dev.ichnion.common.model.Monitor;
import dev.ichnion.common.model.Repositories.Monitors;
import dev.ichnion.common.net.UrlPolicy;
import dev.ichnion.common.service.JobQueue;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class MonitorService {

    static final List<Integer> INTERVALS = List.of(60, 360, 720, 1440);

    private final Monitors monitors;
    private final UrlPolicy urls;
    private final JobQueue jobs;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Guard guard;
    private final IchnionProperties properties;
    private final Clock clock;

    MonitorService(Monitors monitors, UrlPolicy urls, JobQueue jobs, JdbcClient jdbc, TransactionTemplate transaction,
                   Guard guard, IchnionProperties properties, Clock clock) {
        this.monitors = monitors;
        this.urls = urls;
        this.jobs = jobs;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.guard = guard;
        this.properties = properties;
        this.clock = clock;
    }

    Monitor owned(UUID userId, UUID id) {
        return monitors.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Monitor"));
    }

    UUID create(UUID userId, MonitorRequest request) {
        Monitor monitor = new Monitor();
        monitor.setUserId(userId);
        apply(monitor, request);
        monitor.setNextCheckAt(now().plus(Duration.ofMinutes(request.intervalMinutes())));
        UUID jobId = transaction.execute(tx -> {
            // Locking the owner stops parallel requests from slipping past the quota together.
            jdbc.sql("SELECT id FROM users WHERE id = ? FOR UPDATE").param(userId).query(UUID.class).single();
            int limit = properties.limits().monitorsPerUser();
            if (monitors.countByUserId(userId) >= limit) {
                throw ApiException.conflict("MONITOR_LIMIT", "You have reached the limit of " + limit + " monitors");
            }
            monitors.saveAndFlush(monitor);
            guard.audit(userId, "MONITOR_CREATED", "monitor", monitor.getId());
            return jobs.create(monitor.getId(), "MANUAL", now(), Correlation.current()).orElseThrow();
        });
        jobs.dispatch(jobId, Queue.INTERACTIVE, Correlation.current());
        return monitor.getId();
    }

    void update(UUID userId, UUID id, MonitorRequest request) {
        transaction.executeWithoutResult(tx -> {
            Monitor monitor = owned(userId, id);
            if (monitor.getIntervalMinutes() != request.intervalMinutes()) {
                Instant from = monitor.getLastCheckedAt() == null ? now() : monitor.getLastCheckedAt();
                monitor.setNextCheckAt(from.plus(Duration.ofMinutes(request.intervalMinutes())));
            }
            apply(monitor, request);
            guard.audit(userId, "MONITOR_UPDATED", "monitor", id);
        });
    }

    void pause(UUID userId, UUID id) {
        transaction.executeWithoutResult(tx -> {
            owned(userId, id).setStatus(MonitorStatus.PAUSED);
            guard.audit(userId, "MONITOR_PAUSED", "monitor", id);
        });
    }

    /** Also how the owner brings back a monitor that was suspended after repeated failures. */
    void resume(UUID userId, UUID id) {
        transaction.executeWithoutResult(tx -> {
            Monitor monitor = owned(userId, id);
            if (monitor.getStatus() != MonitorStatus.ACTIVE) {
                monitor.setStatus(MonitorStatus.ACTIVE);
                monitor.setConsecutiveFailures(0);
                monitor.setNextCheckAt(now());
                guard.audit(userId, "MONITOR_RESUMED", "monitor", id);
            }
        });
    }

    UUID checkNow(UUID userId, UUID id) {
        owned(userId, id);
        guard.limit("check", userId, properties.limits().manualChecksPerHour(), Duration.ofHours(1));
        String correlationId = Correlation.current();
        UUID jobId = jobs.create(id, "MANUAL", now(), correlationId)
                .orElseThrow(() -> ApiException.conflict("CHECK_IN_PROGRESS", "A check is already running for this monitor"));
        jobs.dispatch(jobId, Queue.INTERACTIVE, correlationId);
        return jobId;
    }

    void delete(UUID userId, UUID id) {
        transaction.executeWithoutResult(tx -> {
            monitors.delete(owned(userId, id));
            guard.audit(userId, "MONITOR_DELETED", "monitor", id);
        });
    }

    /** Validates a page address and how to read it. Shared with previews. */
    String checkSource(String url, String cssSelector, boolean renderJs) {
        String normalised = urls.validate(url).toString();
        if (cssSelector != null && !cssSelector.isBlank()) {
            ContentExtractor.checkSelector(cssSelector);
        }
        if (renderJs && !properties.fetch().renderEnabled()) {
            throw ApiException.badRequest("RENDER_UNAVAILABLE", "JavaScript rendering is not enabled on this server");
        }
        return normalised;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private void apply(Monitor monitor, MonitorRequest request) {
        if (!INTERVALS.contains(request.intervalMinutes())) {
            throw ApiException.badRequest("INVALID_INTERVAL", "Choose one of the offered intervals");
        }
        monitor.setUrl(checkSource(request.url(), request.cssSelector(), request.renderJs()));
        monitor.setName(request.name().strip());
        monitor.setKind(request.kind());
        monitor.setIntervalMinutes(request.intervalMinutes());
        monitor.setCssSelector(blankToNull(request.cssSelector()));
        monitor.setRenderJs(request.renderJs());
        monitor.setSensitivity(request.sensitivity());
        monitor.setNotifyInApp(request.notifyInApp());
        monitor.setNotifyEmail(request.notifyEmail());
        monitor.setRules(request.keywords().stream().map(k -> k.strip().toLowerCase(Locale.ROOT)).distinct().toList(),
                request.categories());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MILLIS);
    }
}
