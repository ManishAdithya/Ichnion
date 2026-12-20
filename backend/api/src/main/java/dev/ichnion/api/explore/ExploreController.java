package dev.ichnion.api.explore;

import dev.ichnion.api.security.Guard;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.api.web.PageResult;
import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.DiffSegment;
import dev.ichnion.common.model.Enums.PublicStatus;
import dev.ichnion.common.model.PublicRecord;
import dev.ichnion.common.model.Repositories.PublicRecords;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The public side. Responses never say who shared a record. */
@RestController
@RequestMapping("/api/public/changes")
class ExploreController {

    enum Reason { PRIVATE_DATA, COPYRIGHT, MISLEADING, ILLEGAL, OTHER }

    record Item(String slug, String title, String sourceUrl, ChangeCategory category, String headline, String oldValue,
                String newValue, Instant detectedAt) {
    }

    record Detail(String slug, String title, String sourceUrl, ChangeCategory category, String headline, String oldValue,
                  String newValue, List<DiffSegment> segments, String previousHash, String currentHash, Instant previousSeenAt,
                  Instant detectedAt, boolean listed) {
    }

    record Report(@NotNull Reason reason, @Size(max = 1000) String details) {
    }

    private final JdbcClient jdbc;
    private final PublicRecords records;
    private final Guard guard;

    ExploreController(JdbcClient jdbc, PublicRecords records, Guard guard) {
        this.jdbc = jdbc;
        this.records = records;
        this.guard = guard;
    }

    @GetMapping
    PageResult<Item> search(@RequestParam(required = false) String q, @RequestParam(required = false) ChangeCategory category,
                            @RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        String where = """
                 FROM public_change_records WHERE status = 'LISTED'
                  AND (:q::text IS NULL OR search @@ websearch_to_tsquery('english', :q))
                  AND (:category::text IS NULL OR category = :category)
                  AND (:from::timestamptz IS NULL OR detected_at >= :from) AND (:to::timestamptz IS NULL OR detected_at < :to)
                """;
        Map<String, Object> params = new HashMap<>();
        params.put("q", q == null || q.isBlank() ? null : q.strip());
        params.put("category", category == null ? null : category.name());
        params.put("from", from == null ? null : Timestamp.from(from));
        params.put("to", to == null ? null : Timestamp.from(to));
        long total = jdbc.sql("SELECT count(*)" + where).params(params).query(Long.class).single();
        params.put("limit", PageResult.size(size));
        params.put("offset", PageResult.offset(page, size));
        List<Item> items = jdbc.sql("SELECT slug, title, source_url, category, headline, old_value, new_value, detected_at" + where
                + " ORDER BY detected_at DESC LIMIT :limit OFFSET :offset").params(params).query(Item.class).list();
        return new PageResult<>(items, total, page, PageResult.size(size));
    }

    @GetMapping("/{slug}")
    Detail get(@PathVariable String slug) {
        PublicRecord r = visible(slug);
        return new Detail(r.getSlug(), r.getTitle(), r.getSourceUrl(), r.getCategory(), r.getHeadline(), r.getOldValue(),
                r.getNewValue(), r.getSegments(), r.getPreviousHash(), r.getCurrentHash(), r.getPreviousSeenAt(), r.getDetectedAt(),
                r.getStatus() == PublicStatus.LISTED);
    }

    @PostMapping("/{slug}/report")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void report(@PathVariable String slug, @Valid @RequestBody Report body) {
        PublicRecord record = visible(slug);
        guard.limit("report", Guard.clientAddress(), 10, Duration.ofHours(1));
        jdbc.sql("INSERT INTO abuse_reports (id, record_id, reason, details) VALUES (?, ?, ?, ?)")
                .params(UUID.randomUUID(), record.getId(), body.reason().name(), body.details()).update();
        guard.audit(null, "RECORD_REPORTED", "public_record", record.getId());
    }

    /** A record waiting for review, or refused for the explorer, still works by link. A removed one does not. */
    private PublicRecord visible(String slug) {
        return records.findBySlug(slug).filter(r -> r.getStatus() != PublicStatus.REMOVED)
                .orElseThrow(() -> ApiException.notFound("Record"));
    }
}
