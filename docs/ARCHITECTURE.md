# Architecture

## Components

```mermaid
flowchart TB
  subgraph Public
    B[Browser]
  end
  subgraph "Web task"
    N[nginx: React files, security headers] --> A[Spring Boot API]
  end
  subgraph "Worker task"
    Q[Queue pollers] --> C[CheckProcessor] --> G[Egress guard]
    Q --> S[Scheduler and housekeeping]
    Q --> T[Notifier and EmailSender]
  end
  E[EventBridge Scheduler] --> L[Scheduler Lambda]
  B --> N
  A --> P[(PostgreSQL)]
  A --> I[[SQS interactive]]
  A -->|read only| O[(S3 snapshots)]
  A -->|account emails| M[SES]
  L --> J[[SQS jobs]]
  I --> Q
  J --> Q
  V[[SQS events]] --> Q
  C --> V
  C --> O
  C --> P
  G --> W((Public web))
  T --> M
```

| Module | Responsibility |
|---|---|
| `backend/common/engine` | Extraction, hashing, diff, classification, scoring. Plain Java with no framework or I/O. |
| `backend/common/net` | URL policy, address policy, egress guard, robots.txt, page fetcher. Plain Java. |
| `backend/common/{model,aws,service}` | Entities, S3, SQS and SES clients, job creation, rate limiting. |
| `backend/api` | HTTP API. Never connects to a submitted address. |
| `backend/worker` | Everything asynchronous. No public port. |
| `frontend` | React single-page app served by nginx, which also proxies `/api`. |

## A check, end to end

```mermaid
sequenceDiagram
  participant S as Scheduler
  participant D as PostgreSQL
  participant J as SQS
  participant W as Worker
  participant O as S3
  S->>D: lock due monitors, insert PENDING job, advance next_check_at (one transaction)
  S->>J: CHECK(jobId), then mark QUEUED
  J->>W: CHECK(jobId)
  W->>D: claim: RUNNING, claims+1, lease 5 min
  W->>W: fetch, extract, hash
  alt hash unchanged
    W->>D: SUCCEEDED, extend last_seen_at
  else changed
    W->>O: put text and source under the job id
    W->>D: if still my claim: SUCCEEDED + snapshot + change (one transaction)
    W->>J: CHANGE(changeId), then set event_published_at
    J->>W: CHANGE: insert notification (unique key) and email row
    W->>J: EMAIL(deliveryId)
    J->>W: EMAIL: mark SENDING, call SES, mark SENT
  end
  W->>J: delete message
```

## What happens when something breaks

| Failure | Result |
|---|---|
| Crash after a commit, before the message is sent | The row stays `PENDING` (jobs) or has no `event_published_at` (changes). The sweeper, run on every tick, sends it. |
| The same message arrives twice | The claim fails for a finished job. Notifications have a unique `dedupe_key`. |
| A worker dies in the middle of a check | The lease expires after 5 minutes and SQS redelivers after 6. The next worker claims the job. |
| A slow worker finishes after losing its lease | Every write checks the `claims` number, so it changes nothing. |
| The site is down | Up to 4 attempts, 30 s, 60 s and 120 s apart plus up to 50% jitter. Then the job is `FAILED` and the monitor waits for its next slot. |
| A monitor fails 5 checks in a row | It is `SUSPENDED` and its owner is told once. |
| An unexpected error (bug, database down) | The message is not deleted. After 5 deliveries SQS moves it to a dead-letter queue, which raises an alarm. |
| A crash while SES is being called | The email ends as `UNKNOWN` and is not resent. A missing email is better than a duplicate, and the in-app notification is unaffected. |
| Two schedulers run at once | `FOR UPDATE SKIP LOCKED`, a unique `(monitor_id, scheduled_for)` and one active job per monitor. |
| Deployment or Spot interruption | The worker stops polling and has 90 seconds to finish. Anything left is redelivered. |

## Change detection

1. **Normalise.** Scripts, styles, hidden elements, navigation, footers and cookie banners are removed. Each block becomes
   a line; a table row becomes one line. Relative times, view counters and clocks are masked.
2. **Hash.** SHA-256 over the lines. The same hash ends the check.
3. **Diff.** Linear-space Myers over lines. Similar lines are paired, then compared word by word.
4. **Classify.** `RuleBasedClassifier` quotes dates, prices and states only when exactly one value differs on each side.
   `JobFieldExtractor` reads recruitment fields and drops any field the page states twice with different values. To add
   another classifier, including a machine-learned one, publish a `ChangeClassifier` bean and set `rule` to its name.
5. **Score.** Category (10 to 40) + keywords (15 each, at most 30) + size of change (up to 20) + preferred category (10).
   The parts are stored and shown. It is a ranking, not a probability.

A change of URL, selector, rendering mode or rule version starts a new baseline, so a settings edit is never reported as a
change to the page. A missing selector or an empty page is a failed check, not "everything was removed".

## Decisions

- **No Redis.** Rate limits and per-host slots are small upserts in unlogged PostgreSQL tables. A cache node would cost about
  as much as the database and add something else to fail. Revisit at several hundred requests per second.
- **The Lambda only sends a tick.** It needs no VPC, database or NAT, and skips the tick when the queue is already behind.
  EventBridge could target SQS directly; the back-pressure check is the reason it does not.
- **Previews go through the queue** so that the internet-facing API never fetches a user-supplied address.
- **JPA for entities, SQL for queues.** Claims, scheduling and counters depend on exact statements, so they are written as SQL.
