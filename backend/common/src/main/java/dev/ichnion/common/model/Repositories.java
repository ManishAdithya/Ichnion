package dev.ichnion.common.model;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Entity access. Set-based and concurrent work uses SQL through JdbcClient in the services that need it. */
public final class Repositories {

    public interface Users extends JpaRepository<User, UUID> {
        Optional<User> findByEmail(String email);
    }

    public interface Monitors extends JpaRepository<Monitor, UUID> {
        Optional<Monitor> findByIdAndUserId(UUID id, UUID userId);

        long countByUserId(UUID userId);
    }

    public interface Snapshots extends JpaRepository<Snapshot, UUID> {
        Optional<Snapshot> findFirstByMonitorIdOrderByCapturedAtDesc(UUID monitorId);

        List<Snapshot> findTop200ByMonitorIdOrderByCapturedAtDesc(UUID monitorId);
    }

    public interface Changes extends JpaRepository<Change, UUID> {
    }

    public interface PublicRecords extends JpaRepository<PublicRecord, UUID> {
        Optional<PublicRecord> findBySlug(String slug);

        Optional<PublicRecord> findByChangeId(UUID changeId);

        List<PublicRecord> findTop100ByStatusOrderByCreatedAt(Enums.PublicStatus status);
    }

    private Repositories() {
    }
}
