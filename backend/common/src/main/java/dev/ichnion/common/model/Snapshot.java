package dev.ichnion.common.model;

import dev.ichnion.common.engine.ExtractedField;
import dev.ichnion.common.engine.JobField;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "snapshots")
@Getter
@Setter
public class Snapshot {

    /** @param config see {@link Monitor#extractionConfig()} */
    public record Extraction(int version, String config, Map<String, Integer> structure,
                             Map<JobField, ExtractedField> jobFields, boolean truncated) {
    }

    @Id
    private UUID id = UUID.randomUUID();
    private UUID monitorId;
    private UUID jobId;
    private String contentHash;
    private String structureHash;
    private String textObjectKey;
    private String sourceObjectKey;
    private String finalUrl;
    private int httpStatus;
    private String contentType;
    private String pageTitle;
    private int byteSize;
    private int lineCount;
    @JdbcTypeCode(SqlTypes.JSON)
    private Extraction extraction;
    private Instant capturedAt;
    private Instant lastSeenAt;
    @CreationTimestamp
    private Instant createdAt;
}
