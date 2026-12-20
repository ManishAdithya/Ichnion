package dev.ichnion.common.model;

/** Status values that mirror the CHECK constraints in the schema. */
public final class Enums {

    public enum Role { USER, ADMIN }

    public enum MonitorKind { GENERAL, JOB }

    /** SUSPENDED is set by the system after repeated failures; PAUSED is set by the owner. */
    public enum MonitorStatus { ACTIVE, PAUSED, SUSPENDED }

    public enum RuleType { KEYWORD, CATEGORY }

    public enum JobOutcome { BASELINE, UNCHANGED, CHANGED }

    public enum PublicStatus { UNLISTED, PENDING, LISTED, REJECTED, REMOVED }

    private Enums() {
    }
}
