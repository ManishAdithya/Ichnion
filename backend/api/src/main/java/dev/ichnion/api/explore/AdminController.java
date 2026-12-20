package dev.ichnion.api.explore;

import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.security.Guard;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.DiffSegment;
import dev.ichnion.common.model.Enums.PublicStatus;
import dev.ichnion.common.model.PublicRecord;
import dev.ichnion.common.model.Repositories.PublicRecords;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Moderation. SecurityConfig restricts /api/admin to administrators. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    enum Decision { APPROVE, REJECT, REMOVE }

    enum Resolution { DISMISS, UPHOLD }

    record Pending(UUID id, String slug, String title, String sourceUrl, ChangeCategory category, String headline, String oldValue,
                   String newValue, List<DiffSegment> segments, Instant detectedAt, Instant createdAt) {
    }

    record ReportItem(UUID id, String slug, String title, String recordStatus, String reason, String details, Instant createdAt) {
    }

    record Review(@NotNull Decision decision, @Size(max = 500) String note) {
    }

    record Resolve(@NotNull Resolution resolution) {
    }

    private final PublicRecords records;
    private final JdbcClient jdbc;
    private final Guard guard;
    private final Clock clock;

    AdminController(PublicRecords records, JdbcClient jdbc, Guard guard, Clock clock) {
        this.records = records;
        this.jdbc = jdbc;
        this.guard = guard;
        this.clock = clock;
    }

    @GetMapping("/records/pending")
    List<Pending> pending() {
        return records.findTop100ByStatusOrderByCreatedAt(PublicStatus.PENDING).stream()
                .map(r -> new Pending(r.getId(), r.getSlug(), r.getTitle(), r.getSourceUrl(), r.getCategory(), r.getHeadline(),
                        r.getOldValue(), r.getNewValue(), r.getSegments(), r.getDetectedAt(), r.getCreatedAt())).toList();
    }

    @PostMapping("/records/{id}/review")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void review(@AuthenticationPrincipal CurrentUser admin, @PathVariable UUID id, @Valid @RequestBody Review body) {
        PublicRecord record = records.findById(id).orElseThrow(() -> ApiException.notFound("Record"));
        if (body.decision() != Decision.REMOVE && record.getStatus() != PublicStatus.PENDING) {
            throw ApiException.conflict("NOT_PENDING", "This record is no longer waiting for review");
        }
        record.setStatus(switch (body.decision()) {
            case APPROVE -> PublicStatus.LISTED;
            case REJECT -> PublicStatus.REJECTED;
            case REMOVE -> PublicStatus.REMOVED;
        });
        record.setReviewedBy(admin.id());
        record.setReviewedAt(clock.instant());
        record.setReviewNote(body.note());
        guard.audit(admin.id(), "RECORD_" + body.decision(), "public_record", id);
    }

    @GetMapping("/reports")
    List<ReportItem> reports() {
        return jdbc.sql("""
                SELECT a.id, r.slug, r.title, r.status AS record_status, a.reason, a.details, a.created_at
                FROM abuse_reports a JOIN public_change_records r ON r.id = a.record_id
                WHERE a.status = 'OPEN' ORDER BY a.created_at LIMIT 100""").query(ReportItem.class).list();
    }

    /** Upholding a report removes the record. */
    @PostMapping("/reports/{id}/resolve")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resolve(@AuthenticationPrincipal CurrentUser admin, @PathVariable UUID id, @Valid @RequestBody Resolve body) {
        boolean uphold = body.resolution() == Resolution.UPHOLD;
        UUID recordId = jdbc.sql("""
                UPDATE abuse_reports SET status = ?, resolved_by = ?, resolved_at = now() WHERE id = ? AND status = 'OPEN'
                RETURNING record_id""").params(uphold ? "UPHELD" : "DISMISSED", admin.id(), id).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Open report"));
        if (uphold) {
            review(admin, recordId, new Review(Decision.REMOVE, "Removed after a report"));
        }
        guard.audit(admin.id(), "REPORT_" + body.resolution(), "abuse_report", id);
    }
}
