package dev.ichnion.common.model;

import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.DiffSegment;
import dev.ichnion.common.model.Enums.PublicStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "public_change_records")
@Getter
@Setter
public class PublicRecord {
    @Id
    private UUID id = UUID.randomUUID();
    private String slug;
    private UUID ownerId;
    private UUID changeId;
    @Enumerated(EnumType.STRING)
    private PublicStatus status;
    private String title;
    private String sourceUrl;
    @Enumerated(EnumType.STRING)
    private ChangeCategory category;
    private String headline;
    private String oldValue;
    private String newValue;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<DiffSegment> segments;
    private String previousHash;
    private String currentHash;
    private Instant previousSeenAt;
    private Instant detectedAt;
    private UUID reviewedBy;
    private Instant reviewedAt;
    private String reviewNote;
    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;
}
