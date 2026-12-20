package dev.ichnion.api.change;

import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.api.web.PageResult;
import dev.ichnion.common.service.SnapshotStore;
import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.DiffEngine;
import dev.ichnion.common.engine.DiffSegment;
import dev.ichnion.common.engine.ExtractedField;
import dev.ichnion.common.engine.JobField;
import dev.ichnion.common.engine.Observation;
import dev.ichnion.common.engine.Relevance;
import dev.ichnion.common.model.Change;
import dev.ichnion.common.model.Monitor;
import dev.ichnion.common.model.Repositories.Changes;
import dev.ichnion.common.model.Repositories.Monitors;
import dev.ichnion.common.model.Repositories.Snapshots;
import dev.ichnion.common.model.Snapshot;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Change history, snapshots and comparisons. Everything is reached through a monitor the caller owns. */
@RestController
class ChangeController {

    record Item(UUID id, UUID monitorId, String monitorName, String url, ChangeCategory category, String headline, String oldValue,
                String newValue, int score, boolean significant, boolean repeated, Instant detectedAt) {
    }

    record Detail(UUID id, UUID monitorId, String monitorName, String url, ChangeCategory category, String headline, String oldValue,
                  String newValue, List<DiffSegment> segments, List<Observation> observations, Map<String, Integer> structureDelta,
                  int score, Relevance relevance, boolean significant, boolean repeated, UUID previousSnapshotId, UUID snapshotId,
                  String previousHash, String currentHash, Instant previousSeenAt, Instant detectedAt, String correlationId) {
    }

    record SnapshotItem(UUID id, UUID monitorId, String contentHash, String structureHash, String finalUrl, int httpStatus,
                        String pageTitle, int byteSize, int lineCount, Instant capturedAt, Instant lastSeenAt,
                        Map<String, Integer> structure, Map<JobField, ExtractedField> jobFields, boolean truncated) {
        static SnapshotItem of(Snapshot s) {
            return new SnapshotItem(s.getId(), s.getMonitorId(), s.getContentHash(), s.getStructureHash(), s.getFinalUrl(),
                    s.getHttpStatus(), s.getPageTitle(), s.getByteSize(), s.getLineCount(), s.getCapturedAt(), s.getLastSeenAt(),
                    s.getExtraction().structure(), s.getExtraction().jobFields(), s.getExtraction().truncated());
        }
    }

    record Comparison(SnapshotItem from, SnapshotItem to, boolean sameSettings, List<DiffSegment> rows) {
    }

    private final JdbcClient jdbc;
    private final Changes changes;
    private final Monitors monitors;
    private final Snapshots snapshots;
    private final SnapshotStore store;
    private final DiffEngine diff = new DiffEngine();

    ChangeController(JdbcClient jdbc, Changes changes, Monitors monitors, Snapshots snapshots, SnapshotStore store) {
        this.jdbc = jdbc;
        this.changes = changes;
        this.monitors = monitors;
        this.snapshots = snapshots;
        this.store = store;
    }

    @GetMapping("/api/changes")
    PageResult<Item> list(@AuthenticationPrincipal CurrentUser user, @RequestParam(required = false) UUID monitor,
                          @RequestParam(required = false) ChangeCategory category, @RequestParam(required = false) String q,
                          @RequestParam(defaultValue = "false") boolean significantOnly,
                          @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
                          @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        String tables = """
                FROM changes c JOIN monitors m ON m.id = c.monitor_id
                WHERE m.user_id = :user AND (:monitor::uuid IS NULL OR m.id = :monitor)
                  AND (:category::text IS NULL OR c.category = :category) AND (NOT :significant OR c.significant)
                  AND (:from::timestamptz IS NULL OR c.detected_at >= :from) AND (:to::timestamptz IS NULL OR c.detected_at < :to)
                  AND (:q::text IS NULL OR c.headline ILIKE :q OR c.old_value ILIKE :q OR c.new_value ILIKE :q
                       OR m.name ILIKE :q OR c.segments::text ILIKE :q)
                """;
        Map<String, Object> params = new HashMap<>();
        params.put("user", user.id());
        params.put("monitor", monitor);
        params.put("category", category == null ? null : category.name());
        params.put("significant", significantOnly);
        params.put("from", from == null ? null : Timestamp.from(from));
        params.put("to", to == null ? null : Timestamp.from(to));
        params.put("q", PageResult.like(q));
        long total = jdbc.sql("SELECT count(*) " + tables).params(params).query(Long.class).single();
        params.put("limit", PageResult.size(size));
        params.put("offset", PageResult.offset(page, size));
        List<Item> items = jdbc.sql("""
                SELECT c.id, c.monitor_id, m.name AS monitor_name, m.url, c.category, c.headline, c.old_value, c.new_value,
                       c.score, c.significant, c.repeated, c.detected_at
                """ + tables + "ORDER BY c.detected_at DESC LIMIT :limit OFFSET :offset").params(params).query(Item.class).list();
        return new PageResult<>(items, total, page, PageResult.size(size));
    }

    @GetMapping("/api/changes/{id}")
    Detail get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        Change c = changes.findById(id).orElseThrow(() -> ApiException.notFound("Change"));
        Monitor m = monitors.findByIdAndUserId(c.getMonitorId(), user.id()).orElseThrow(() -> ApiException.notFound("Change"));
        return new Detail(c.getId(), m.getId(), m.getName(), m.getUrl(), c.getCategory(), c.getHeadline(), c.getOldValue(),
                c.getNewValue(), c.getSegments(), c.getObservations(), c.getStructureDelta(), c.getScore(), c.getScoreBreakdown(),
                c.isSignificant(), c.isRepeated(), c.getPreviousSnapshotId(), c.getSnapshotId(), c.getPreviousHash(),
                c.getCurrentHash(), c.getPreviousSeenAt(), c.getDetectedAt(), c.getCorrelationId());
    }

    @GetMapping("/api/monitors/{id}/snapshots")
    List<SnapshotItem> snapshots(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        if (monitors.findByIdAndUserId(id, user.id()).isEmpty()) {
            throw ApiException.notFound("Monitor");
        }
        return snapshots.findTop200ByMonitorIdOrderByCapturedAtDesc(id).stream().map(SnapshotItem::of).toList();
    }

    /** The page source exactly as received, as inert text. The browser never gets it as HTML. */
    @GetMapping("/api/snapshots/{id}/source")
    ResponseEntity<byte[]> source(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        Snapshot snapshot = owned(user, id);
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"snapshot-" + id + ".html.txt\"")
                .body(read(snapshot.getSourceObjectKey()));
    }

    @GetMapping("/api/compare")
    Comparison compare(@AuthenticationPrincipal CurrentUser user, @RequestParam UUID from, @RequestParam UUID to) {
        Snapshot a = owned(user, from);
        Snapshot b = owned(user, to);
        if (!a.getMonitorId().equals(b.getMonitorId())) {
            throw ApiException.badRequest("DIFFERENT_MONITORS", "Choose two snapshots of the same page");
        }
        boolean sameSettings = a.getExtraction().config().equals(b.getExtraction().config())
                && a.getExtraction().version() == b.getExtraction().version();
        return new Comparison(SnapshotItem.of(a), SnapshotItem.of(b), sameSettings, diff.compare(lines(a), lines(b)));
    }

    private Snapshot owned(CurrentUser user, UUID id) {
        Snapshot snapshot = snapshots.findById(id).orElseThrow(() -> ApiException.notFound("Snapshot"));
        if (monitors.findByIdAndUserId(snapshot.getMonitorId(), user.id()).isEmpty()) {
            throw ApiException.notFound("Snapshot");
        }
        return snapshot;
    }

    private List<String> lines(Snapshot snapshot) {
        return new String(read(snapshot.getTextObjectKey()), StandardCharsets.UTF_8).lines().toList();
    }

    private byte[] read(String objectKey) {
        return store.find(objectKey).orElseThrow(() ->
                new ApiException(HttpStatus.GONE, "CONTENT_GONE", "The stored content of this version is no longer available"));
    }
}
