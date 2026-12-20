package dev.ichnion.common.model;

import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.DiffSegment;
import dev.ichnion.common.engine.Observation;
import dev.ichnion.common.engine.Relevance;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "changes")
@Getter
@Setter
public class Change {
    @Id
    private UUID id = UUID.randomUUID();
    private UUID monitorId;
    private UUID previousSnapshotId;
    private UUID snapshotId;
    private String previousHash;
    private String currentHash;
    private Instant previousSeenAt;
    @Enumerated(EnumType.STRING)
    private ChangeCategory category;
    private String headline;
    private String oldValue;
    private String newValue;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<DiffSegment> segments;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<Observation> observations;
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Integer> structureDelta;
    private int score;
    @JdbcTypeCode(SqlTypes.JSON)
    private Relevance scoreBreakdown;
    private boolean significant;
    private boolean repeated;
    private String correlationId;
    private Instant eventPublishedAt;
    private Instant detectedAt;
    @CreationTimestamp
    private Instant createdAt;
}
