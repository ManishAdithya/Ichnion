package dev.ichnion.common.model;

import dev.ichnion.common.engine.Sensitivity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "users")
@Getter
@Setter
public class User {
    @Id
    private UUID id = UUID.randomUUID();
    private String email;
    private String passwordHash;
    private String displayName;
    @Enumerated(EnumType.STRING)
    private Enums.Role role = Enums.Role.USER;
    private Instant emailVerifiedAt;
    private boolean emailNotifications = true;
    private int emailMinScore;
    private int defaultIntervalMinutes = 1440;
    @Enumerated(EnumType.STRING)
    private Sensitivity defaultSensitivity = Sensitivity.MEDIUM;
    private int retentionDays = 180;
    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;
}
