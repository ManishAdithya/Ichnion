# Database

PostgreSQL 17, migrated by Flyway from `backend/common/src/main/resources/db/migration`. Both services run migrations on
start; Flyway's lock makes that safe. Hibernate only validates the schema.

```mermaid
erDiagram
  users ||--o{ sessions : has
  users ||--o{ email_verification_tokens : has
  users ||--o{ password_reset_tokens : has
  users ||--o{ monitors : owns
  users ||--o{ collections : owns
  users ||--o{ preview_requests : asks
  monitors ||--o{ monitoring_rules : "keywords, categories"
  monitors ||--o{ monitoring_jobs : runs
  monitors ||--o{ snapshots : has
  monitors ||--o{ changes : has
  snapshots ||--o| changes : "introduced by"
  changes ||--o{ notifications : causes
  notifications ||--o| email_deliveries : "sent as"
  collections ||--o{ collection_monitors : contains
  monitors ||--o{ collection_monitors : "member of"
  changes |o--o| public_change_records : "copied to"
  public_change_records ||--o{ abuse_reports : receives
```

Also: `audit_logs`, `rate_limits`, `domain_slots`, `storage_deletions`.

## Design notes

- **Page content lives in S3, evidence of a change lives here.** `changes.segments` keeps the differing lines (at most 300),
  so a timeline needs no S3 reads.
- **Constraints carry the guarantees.** One active job per monitor (partial unique index), one snapshot per job, one change
  per snapshot, one notification per event. The code relies on the database to refuse duplicates instead of checking first.
- **`monitoring_jobs.claims` is a fencing token.** It rises with each claim and every later write compares it.
- **`snapshots.last_seen_at`** is extended while the hash is unchanged, so a version knows the whole period it was observed.
- **Public records are copies.** They survive retention and deletion of the monitor, and contain no monitor name or keywords.
  They are deleted with the owner's account.
- **S3 clean-up is transactional.** A trigger on `snapshots` writes object keys to `storage_deletions`, whatever caused the
  delete. The worker then removes the files and the rows.
- **`audit_logs.user_id` has no foreign key** so that the trail outlives an account.
- **Unlogged tables** hold rate limits and host slots. They are emptied by a crash, which is harmless.
- **Tokens are stored as SHA-256 hashes.** They are 256-bit random values, so a fast hash is enough. Passwords use bcrypt.

## Retention

| Data | Kept for |
|---|---|
| Snapshots and changes | The owner's setting, 7 to 365 days (default 180). The newest snapshot of a monitor always stays. |
| Finished jobs | 90 days |
| Audit log | 400 days |
| Sessions | 30 days, or 14 days without use |
| Previews, rate limits | 1 day |
