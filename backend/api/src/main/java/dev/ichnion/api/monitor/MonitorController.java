package dev.ichnion.api.monitor;

import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.web.PageResult;
import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.Sensitivity;
import dev.ichnion.common.model.Enums.MonitorKind;
import dev.ichnion.common.model.Enums.MonitorStatus;
import dev.ichnion.common.model.Monitor;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/monitors")
class MonitorController {

    record Item(UUID id, String name, String url, MonitorKind kind, MonitorStatus status, int intervalMinutes, Instant lastCheckedAt,
                Instant nextCheckAt, String lastErrorCode, String lastErrorMessage, boolean checking, long changeCount,
                UUID latestChangeId, String latestChangeHeadline, ChangeCategory latestChangeCategory, Instant latestChangeAt) {
    }

    record Detail(UUID id, String name, String url, MonitorKind kind, MonitorStatus status, int intervalMinutes, String cssSelector,
                  boolean renderJs, Sensitivity sensitivity, List<String> keywords, Set<ChangeCategory> categories,
                  boolean notifyInApp, boolean notifyEmail, Instant lastCheckedAt, Instant lastSuccessAt, Instant nextCheckAt,
                  String lastErrorCode, String lastErrorMessage, int consecutiveFailures, Instant createdAt, boolean checking,
                  long snapshotCount, long changeCount, List<UUID> collectionIds) {
    }

    record Job(UUID id, String triggerType, String status, String outcome, int attempts, String errorCode, String errorMessage,
               Integer fetchMs, Integer detectMs, String correlationId, Instant createdAt, Instant finishedAt) {
    }

    private static final String CHECKING = "EXISTS (SELECT 1 FROM monitoring_jobs j WHERE j.monitor_id = m.id "
            + "AND j.status IN ('PENDING', 'QUEUED', 'RUNNING', 'RETRY'))";

    private final MonitorService service;
    private final JdbcClient jdbc;

    MonitorController(MonitorService service, JdbcClient jdbc) {
        this.service = service;
        this.jdbc = jdbc;
    }

    @GetMapping
    PageResult<Item> list(@AuthenticationPrincipal CurrentUser user, @RequestParam(required = false) String q,
                          @RequestParam(required = false) MonitorStatus status, @RequestParam(required = false) UUID collection,
                          @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        String where = """
                WHERE m.user_id = :user AND (:q::text IS NULL OR m.name ILIKE :q OR m.url ILIKE :q)
                  AND (:status::text IS NULL OR m.status = :status)
                  AND (:collection::uuid IS NULL OR EXISTS (
                      SELECT 1 FROM collection_monitors cm WHERE cm.monitor_id = m.id AND cm.collection_id = :collection))
                """;
        Map<String, Object> params = new java.util.HashMap<>();
        params.put("user", user.id());
        params.put("q", PageResult.like(q));
        params.put("status", status == null ? null : status.name());
        params.put("collection", collection);
        long total = jdbc.sql("SELECT count(*) FROM monitors m " + where).params(params).query(Long.class).single();
        params.put("limit", PageResult.size(size));
        params.put("offset", PageResult.offset(page, size));
        List<Item> items = jdbc.sql("""
                SELECT m.id, m.name, m.url, m.kind, m.status, m.interval_minutes, m.last_checked_at, m.next_check_at,
                       m.last_error_code, m.last_error_message,""" + " " + CHECKING + " AS checking,\n" + """
                       (SELECT count(*) FROM changes c WHERE c.monitor_id = m.id) AS change_count,
                       l.id AS latest_change_id, l.headline AS latest_change_headline, l.category AS latest_change_category,
                       l.detected_at AS latest_change_at
                FROM monitors m
                LEFT JOIN LATERAL (SELECT id, headline, category, detected_at FROM changes c WHERE c.monitor_id = m.id
                                   ORDER BY detected_at DESC LIMIT 1) l ON true
                """ + where + "ORDER BY m.created_at DESC LIMIT :limit OFFSET :offset").params(params).query(Item.class).list();
        return new PageResult<>(items, total, page, PageResult.size(size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Detail create(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody MonitorRequest body) {
        return get(user, service.create(user.id(), body));
    }

    @GetMapping("/{id}")
    Detail get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        Monitor m = service.owned(user.id(), id);
        boolean checking = jdbc.sql("SELECT " + CHECKING + " FROM monitors m WHERE m.id = ?").param(id).query(Boolean.class).single();
        long snapshots = jdbc.sql("SELECT count(*) FROM snapshots WHERE monitor_id = ?").param(id).query(Long.class).single();
        long changes = jdbc.sql("SELECT count(*) FROM changes WHERE monitor_id = ?").param(id).query(Long.class).single();
        List<UUID> collections = jdbc.sql("SELECT collection_id FROM collection_monitors WHERE monitor_id = ?").param(id).query(UUID.class).list();
        return new Detail(m.getId(), m.getName(), m.getUrl(), m.getKind(), m.getStatus(), m.getIntervalMinutes(), m.getCssSelector(),
                m.isRenderJs(), m.getSensitivity(), m.keywords(), m.preferredCategories(), m.isNotifyInApp(), m.isNotifyEmail(),
                m.getLastCheckedAt(), m.getLastSuccessAt(), m.getNextCheckAt(), m.getLastErrorCode(), m.getLastErrorMessage(),
                m.getConsecutiveFailures(), m.getCreatedAt(), checking, snapshots, changes, collections);
    }

    @PutMapping("/{id}")
    Detail update(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @Valid @RequestBody MonitorRequest body) {
        service.update(user.id(), id, body);
        return get(user, id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        service.delete(user.id(), id);
    }

    @PostMapping("/{id}/pause")
    Detail pause(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        service.pause(user.id(), id);
        return get(user, id);
    }

    @PostMapping("/{id}/resume")
    Detail resume(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        service.resume(user.id(), id);
        return get(user, id);
    }

    @PostMapping("/{id}/check")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, UUID> check(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return Map.of("jobId", service.checkNow(user.id(), id));
    }

    @GetMapping("/{id}/jobs")
    List<Job> jobs(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        service.owned(user.id(), id);
        return jdbc.sql("""
                SELECT id, trigger_type, status, outcome, attempts, error_code, error_message, fetch_ms, detect_ms,
                       correlation_id, created_at, finished_at
                FROM monitoring_jobs WHERE monitor_id = ? ORDER BY created_at DESC LIMIT 50""").param(id).query(Job.class).list();
    }
}
