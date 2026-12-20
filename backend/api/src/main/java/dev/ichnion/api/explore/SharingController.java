package dev.ichnion.api.explore;

import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.security.Guard;
import dev.ichnion.api.security.Tokens;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.model.Change;
import dev.ichnion.common.model.Enums.PublicStatus;
import dev.ichnion.common.model.Monitor;
import dev.ichnion.common.model.PublicRecord;
import dev.ichnion.common.model.Repositories.Changes;
import dev.ichnion.common.model.Repositories.Monitors;
import dev.ichnion.common.model.Repositories.PublicRecords;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets an owner publish one change. Sharing creates a copy reachable by link; appearing in the public explorer also
 * needs a moderator's approval. Nothing is ever published without this call.
 */
@RestController
@RequestMapping("/api/changes/{changeId}/share")
public class SharingController {

    /** @param title chosen for the public; the private monitor name is never used */
    record Request(@NotBlank @Size(max = 160) String title, boolean listInExplorer) {
    }

    record Share(String slug, PublicStatus status, String title, String sourceUrl, String reviewNote) {
        static Share of(PublicRecord r) {
            return new Share(r.getSlug(), r.getStatus(), r.getTitle(), r.getSourceUrl(), r.getReviewNote());
        }
    }

    private final Changes changes;
    private final Monitors monitors;
    private final PublicRecords records;
    private final Guard guard;

    SharingController(Changes changes, Monitors monitors, PublicRecords records, Guard guard) {
        this.changes = changes;
        this.monitors = monitors;
        this.records = records;
        this.guard = guard;
    }

    @GetMapping
    ResponseEntity<Share> get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID changeId) {
        owned(user, changeId);
        return records.findByChangeId(changeId).map(r -> ResponseEntity.ok(Share.of(r))).orElse(ResponseEntity.noContent().build());
    }

    @PutMapping
    @Transactional
    public Share share(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID changeId, @Valid @RequestBody Request body) {
        Change change = owned(user, changeId);
        guard.limit("share", user.id(), 30, Duration.ofHours(1));
        PublicRecord record = records.findByChangeId(changeId).orElseGet(PublicRecord::new);
        if (record.getStatus() == PublicStatus.REMOVED) {
            throw ApiException.conflict("REMOVED", "A moderator removed this record, so it cannot be shared again");
        }
        if (record.getSlug() == null) {
            Monitor monitor = monitors.findById(change.getMonitorId()).orElseThrow();
            record.setSlug(Tokens.create(12));
            record.setOwnerId(user.id());
            record.setChangeId(changeId);
            record.setSourceUrl(monitor.getUrl());
            record.setCategory(change.getCategory());
            record.setHeadline(change.getHeadline());
            record.setOldValue(change.getOldValue());
            record.setNewValue(change.getNewValue());
            record.setSegments(change.getSegments());
            record.setPreviousHash(change.getPreviousHash());
            record.setCurrentHash(change.getCurrentHash());
            record.setPreviousSeenAt(change.getPreviousSeenAt());
            record.setDetectedAt(change.getDetectedAt());
        }
        // Any edit goes back through review, otherwise an approved title could be swapped afterwards.
        record.setTitle(body.title().strip());
        record.setStatus(body.listInExplorer() ? PublicStatus.PENDING : PublicStatus.UNLISTED);
        guard.audit(user.id(), body.listInExplorer() ? "CHANGE_SUBMITTED" : "CHANGE_SHARED", "public_record", record.getId());
        return Share.of(records.save(record));
    }

    @DeleteMapping
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unshare(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID changeId) {
        owned(user, changeId);
        records.findByChangeId(changeId).ifPresent(r -> {
            if (r.getStatus() == PublicStatus.REMOVED) {
                throw ApiException.conflict("REMOVED", "A moderator already removed this record");
            }
            records.delete(r);
            guard.audit(user.id(), "CHANGE_UNSHARED", "public_record", r.getId());
        });
    }

    private Change owned(CurrentUser user, UUID changeId) {
        return changes.findById(changeId)
                .filter(c -> monitors.findByIdAndUserId(c.getMonitorId(), user.id()).isPresent())
                .orElseThrow(() -> ApiException.notFound("Change"));
    }
}
