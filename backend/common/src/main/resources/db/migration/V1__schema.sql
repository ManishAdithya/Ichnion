-- Ichnion schema. Design notes are in docs/DATABASE.md.

CREATE TABLE users (
    id                       uuid PRIMARY KEY,
    email                    varchar(254) NOT NULL UNIQUE CHECK (email = lower(email)),
    password_hash            varchar(255) NOT NULL,
    display_name             varchar(80)  NOT NULL,
    role                     varchar(16)  NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    email_verified_at        timestamptz,
    email_notifications      boolean      NOT NULL DEFAULT true,
    email_min_score          integer      NOT NULL DEFAULT 0 CHECK (email_min_score BETWEEN 0 AND 100),
    default_interval_minutes integer      NOT NULL DEFAULT 1440,
    default_sensitivity      varchar(16)  NOT NULL DEFAULT 'MEDIUM',
    retention_days           integer      NOT NULL DEFAULT 180 CHECK (retention_days BETWEEN 7 AND 365),
    created_at               timestamptz  NOT NULL DEFAULT now(),
    updated_at               timestamptz  NOT NULL DEFAULT now()
);

CREATE TABLE sessions (
    id           uuid PRIMARY KEY,
    user_id      uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    token_hash   varchar(64) NOT NULL UNIQUE,                -- SHA-256 of the cookie value
    user_agent   varchar(255),
    ip_address   varchar(45),
    created_at   timestamptz NOT NULL DEFAULT now(),
    last_seen_at timestamptz NOT NULL DEFAULT now(),
    expires_at   timestamptz NOT NULL
);
CREATE INDEX sessions_user_idx ON sessions (user_id);
CREATE INDEX sessions_expiry_idx ON sessions (expires_at);

CREATE TABLE email_verification_tokens (
    id         uuid PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    token_hash varchar(64) NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX email_verification_tokens_user_idx ON email_verification_tokens (user_id);

CREATE TABLE password_reset_tokens (
    id         uuid PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    token_hash varchar(64) NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    used_at    timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX password_reset_tokens_user_idx ON password_reset_tokens (user_id);

CREATE TABLE monitors (
    id                   uuid PRIMARY KEY,
    user_id              uuid          NOT NULL REFERENCES users ON DELETE CASCADE,
    name                 varchar(120)  NOT NULL,
    url                  varchar(2048) NOT NULL,
    kind                 varchar(16)   NOT NULL DEFAULT 'GENERAL' CHECK (kind IN ('GENERAL', 'JOB')),
    interval_minutes     integer       NOT NULL CHECK (interval_minutes IN (60, 360, 720, 1440)),
    css_selector         varchar(500),
    render_js            boolean       NOT NULL DEFAULT false,
    sensitivity          varchar(16)   NOT NULL DEFAULT 'MEDIUM' CHECK (sensitivity IN ('LOW', 'MEDIUM', 'HIGH')),
    notify_in_app        boolean       NOT NULL DEFAULT true,
    notify_email         boolean       NOT NULL DEFAULT true,
    status               varchar(16)   NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'PAUSED', 'SUSPENDED')),
    next_check_at        timestamptz   NOT NULL,
    last_checked_at      timestamptz,
    last_success_at      timestamptz,
    last_error_code      varchar(40),
    last_error_message   varchar(500),
    consecutive_failures integer       NOT NULL DEFAULT 0,
    created_at           timestamptz   NOT NULL DEFAULT now(),
    updated_at           timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX monitors_user_idx ON monitors (user_id, created_at DESC);
CREATE INDEX monitors_due_idx ON monitors (next_check_at) WHERE status = 'ACTIVE';

CREATE TABLE monitoring_rules (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    monitor_id uuid         NOT NULL REFERENCES monitors ON DELETE CASCADE,
    rule_type  varchar(16)  NOT NULL CHECK (rule_type IN ('KEYWORD', 'CATEGORY')),
    value      varchar(100) NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (monitor_id, rule_type, value)
);

CREATE TABLE monitoring_jobs (
    id             uuid PRIMARY KEY,
    monitor_id     uuid        NOT NULL REFERENCES monitors ON DELETE CASCADE,
    trigger_type   varchar(16) NOT NULL CHECK (trigger_type IN ('SCHEDULED', 'MANUAL')),
    scheduled_for  timestamptz NOT NULL,
    status         varchar(16) NOT NULL DEFAULT 'PENDING'
                   CHECK (status IN ('PENDING', 'QUEUED', 'RUNNING', 'RETRY', 'SUCCEEDED', 'FAILED')),
    outcome        varchar(16) CHECK (outcome IN ('BASELINE', 'UNCHANGED', 'CHANGED')),
    attempts       integer     NOT NULL DEFAULT 0,
    claims         integer     NOT NULL DEFAULT 0,           -- fencing token: a stale worker cannot finish a job
    lease_until    timestamptz,
    correlation_id varchar(64) NOT NULL,
    error_code     varchar(40),
    error_message  varchar(500),
    fetch_ms       integer,
    detect_ms      integer,
    started_at     timestamptz,
    finished_at    timestamptz,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    UNIQUE (monitor_id, scheduled_for)
);
-- At most one job in flight per monitor. This also makes concurrent schedulers safe.
CREATE UNIQUE INDEX monitoring_jobs_one_active ON monitoring_jobs (monitor_id)
    WHERE status IN ('PENDING', 'QUEUED', 'RUNNING', 'RETRY');
CREATE INDEX monitoring_jobs_open_idx ON monitoring_jobs (updated_at)
    WHERE status IN ('PENDING', 'QUEUED', 'RUNNING', 'RETRY');
CREATE INDEX monitoring_jobs_history_idx ON monitoring_jobs (monitor_id, created_at DESC);

CREATE TABLE snapshots (
    id                uuid PRIMARY KEY,
    monitor_id        uuid          NOT NULL REFERENCES monitors ON DELETE CASCADE,
    job_id            uuid          NOT NULL UNIQUE,         -- one snapshot per job, whatever the retries
    content_hash      varchar(64)   NOT NULL,
    structure_hash    varchar(64)   NOT NULL,
    text_object_key   varchar(300)  NOT NULL,
    source_object_key varchar(300)  NOT NULL,
    final_url         varchar(2048) NOT NULL,
    http_status       integer       NOT NULL,
    content_type      varchar(120),
    page_title        varchar(300),
    byte_size         integer       NOT NULL,
    line_count        integer       NOT NULL,
    extraction        jsonb         NOT NULL,                -- structure counts, job fields, normalizer version
    captured_at       timestamptz   NOT NULL,
    last_seen_at      timestamptz   NOT NULL,                -- extended while the hash stays the same
    created_at        timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX snapshots_monitor_idx ON snapshots (monitor_id, captured_at DESC);

CREATE TABLE changes (
    id                   uuid PRIMARY KEY,
    monitor_id           uuid         NOT NULL REFERENCES monitors ON DELETE CASCADE,
    previous_snapshot_id uuid         REFERENCES snapshots ON DELETE SET NULL,
    snapshot_id          uuid         NOT NULL UNIQUE REFERENCES snapshots ON DELETE CASCADE,
    previous_hash        varchar(64)  NOT NULL,
    current_hash         varchar(64)  NOT NULL,
    previous_seen_at     timestamptz  NOT NULL,
    category             varchar(20)  NOT NULL,
    headline             varchar(200) NOT NULL,
    old_value            varchar(500),
    new_value            varchar(500),
    segments             jsonb        NOT NULL,
    observations         jsonb        NOT NULL,
    structure_delta      jsonb        NOT NULL,
    score                integer      NOT NULL CHECK (score BETWEEN 0 AND 100),
    score_breakdown      jsonb        NOT NULL,
    significant          boolean      NOT NULL,
    repeated             boolean      NOT NULL DEFAULT false,
    correlation_id       varchar(64)  NOT NULL,
    event_published_at   timestamptz,
    detected_at          timestamptz  NOT NULL,
    created_at           timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX changes_monitor_idx ON changes (monitor_id, detected_at DESC);
CREATE INDEX changes_previous_idx ON changes (previous_snapshot_id);
CREATE INDEX changes_unpublished_idx ON changes (created_at) WHERE event_published_at IS NULL;

CREATE TABLE notifications (
    id         uuid PRIMARY KEY,
    user_id    uuid          NOT NULL REFERENCES users ON DELETE CASCADE,
    monitor_id uuid          REFERENCES monitors ON DELETE CASCADE,
    change_id  uuid          REFERENCES changes ON DELETE CASCADE,
    type       varchar(24)   NOT NULL CHECK (type IN ('CHANGE', 'MONITOR_SUSPENDED')),
    title      varchar(200)  NOT NULL,
    body       varchar(1200) NOT NULL,
    important  boolean       NOT NULL DEFAULT false,
    in_app     boolean       NOT NULL DEFAULT true,
    dedupe_key varchar(120)  NOT NULL UNIQUE,                -- makes event redelivery harmless
    read_at    timestamptz,
    created_at timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX notifications_user_idx ON notifications (user_id, created_at DESC);
CREATE INDEX notifications_unread_idx ON notifications (user_id) WHERE read_at IS NULL AND in_app;

CREATE TABLE email_deliveries (
    id                  uuid PRIMARY KEY,
    notification_id     uuid        NOT NULL UNIQUE REFERENCES notifications ON DELETE CASCADE,
    status              varchar(16) NOT NULL DEFAULT 'PENDING'
                        CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'FAILED', 'UNKNOWN')),
    attempts            integer     NOT NULL DEFAULT 0,
    next_attempt_at     timestamptz NOT NULL DEFAULT now(),
    provider_message_id varchar(200),
    error_message       varchar(500),
    sent_at             timestamptz,
    created_at          timestamptz NOT NULL DEFAULT now(),
    updated_at          timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX email_deliveries_open_idx ON email_deliveries (next_attempt_at) WHERE status IN ('PENDING', 'SENDING');

CREATE TABLE collections (
    id          uuid PRIMARY KEY,
    user_id     uuid         NOT NULL REFERENCES users ON DELETE CASCADE,
    name        varchar(80)  NOT NULL,
    description varchar(300),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (user_id, name)
);

CREATE TABLE collection_monitors (
    collection_id uuid        NOT NULL REFERENCES collections ON DELETE CASCADE,
    monitor_id    uuid        NOT NULL REFERENCES monitors ON DELETE CASCADE,
    created_at    timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (collection_id, monitor_id)
);
CREATE INDEX collection_monitors_monitor_idx ON collection_monitors (monitor_id);

-- A public record is a copy made when the owner shares. It never refers to the monitor's name or keywords.
CREATE TABLE public_change_records (
    id               uuid PRIMARY KEY,
    slug             varchar(32)   NOT NULL UNIQUE,
    owner_id         uuid          NOT NULL REFERENCES users ON DELETE CASCADE,
    change_id        uuid          UNIQUE REFERENCES changes ON DELETE SET NULL,
    status           varchar(16)   NOT NULL CHECK (status IN ('UNLISTED', 'PENDING', 'LISTED', 'REJECTED', 'REMOVED')),
    title            varchar(160)  NOT NULL,
    source_url       varchar(2048) NOT NULL,
    category         varchar(20)   NOT NULL,
    headline         varchar(200)  NOT NULL,
    old_value        varchar(500),
    new_value        varchar(500),
    segments         jsonb         NOT NULL,
    previous_hash    varchar(64)   NOT NULL,
    current_hash     varchar(64)   NOT NULL,
    previous_seen_at timestamptz   NOT NULL,
    detected_at      timestamptz   NOT NULL,
    reviewed_by      uuid          REFERENCES users ON DELETE SET NULL,
    reviewed_at      timestamptz,
    review_note      varchar(500),
    created_at       timestamptz   NOT NULL DEFAULT now(),
    updated_at       timestamptz   NOT NULL DEFAULT now(),
    search           tsvector GENERATED ALWAYS AS (
        to_tsvector('english', title || ' ' || headline || ' ' || source_url || ' ' ||
                               coalesce(old_value, '') || ' ' || coalesce(new_value, ''))) STORED
);
CREATE INDEX public_records_listed_idx ON public_change_records (detected_at DESC) WHERE status = 'LISTED';
CREATE INDEX public_records_search_idx ON public_change_records USING gin (search);
CREATE INDEX public_records_owner_idx ON public_change_records (owner_id);

CREATE TABLE abuse_reports (
    id          uuid PRIMARY KEY,
    record_id   uuid         NOT NULL REFERENCES public_change_records ON DELETE CASCADE,
    reason      varchar(24)  NOT NULL CHECK (reason IN ('PRIVATE_DATA', 'COPYRIGHT', 'MISLEADING', 'ILLEGAL', 'OTHER')),
    details     varchar(1000),
    status      varchar(16)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'DISMISSED', 'UPHELD')),
    resolved_by uuid         REFERENCES users ON DELETE SET NULL,
    resolved_at timestamptz,
    created_at  timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX abuse_reports_open_idx ON abuse_reports (created_at) WHERE status = 'OPEN';

-- No foreign key on user_id: the trail has to outlive the account.
CREATE TABLE audit_logs (
    id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id        uuid,
    action         varchar(60) NOT NULL,
    entity_type    varchar(40),
    entity_id      varchar(64),
    ip_address     varchar(45),
    correlation_id varchar(64),
    created_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_logs_user_idx ON audit_logs (user_id, created_at DESC);
CREATE INDEX audit_logs_created_idx ON audit_logs (created_at);

CREATE TABLE preview_requests (
    id            uuid PRIMARY KEY,
    user_id       uuid          NOT NULL REFERENCES users ON DELETE CASCADE,
    url           varchar(2048) NOT NULL,
    css_selector  varchar(500),
    render_js     boolean       NOT NULL DEFAULT false,
    kind          varchar(16)   NOT NULL DEFAULT 'GENERAL',
    status        varchar(16)   NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED')),
    result        jsonb,
    error_code    varchar(40),
    error_message varchar(500),
    created_at    timestamptz   NOT NULL DEFAULT now(),
    updated_at    timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX preview_requests_created_idx ON preview_requests (created_at);

-- Coordination state. Losing it in a crash is harmless, so it skips the write-ahead log.
CREATE UNLOGGED TABLE rate_limits (
    bucket       varchar(160) NOT NULL,
    window_start timestamptz  NOT NULL,
    hits         integer      NOT NULL,
    PRIMARY KEY (bucket, window_start)
);
CREATE UNLOGGED TABLE domain_slots (
    host            varchar(255) PRIMARY KEY,
    next_allowed_at timestamptz  NOT NULL
);

-- Objects to delete from S3, written in the same transaction that drops the rows pointing at them.
CREATE TABLE storage_deletions (
    object_key varchar(300) PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now()
);

-- Covers every path that removes a snapshot: retention, monitor deletion and account deletion.
CREATE FUNCTION queue_snapshot_objects() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO storage_deletions (object_key) VALUES (OLD.text_object_key), (OLD.source_object_key)
    ON CONFLICT DO NOTHING;
    RETURN OLD;
END $$;
CREATE TRIGGER snapshots_queue_objects AFTER DELETE ON snapshots
    FOR EACH ROW EXECUTE FUNCTION queue_snapshot_objects();
