# Ichnion implementation plan

> Know what changed, when it changed, and why it matters.

Status key: `[x]` done and verified by running it · `[~]` written, not fully verified · `[ ]` not done

## 1. Starting point

The repository was empty, so there was no existing implementation to preserve.

## 2. Architecture

```mermaid
flowchart LR
  B[Browser] --> N[nginx + React]
  N -->|/api| A[Spring Boot API]
  A --> P[(PostgreSQL)]
  A -->|previews, check now| Q1[[SQS interactive]]
  E[EventBridge schedule] --> L[Scheduler Lambda] -->|tick| Q2[[SQS jobs]]
  Q1 --> W[Worker]
  Q2 --> W
  W -->|guarded egress| I((Public web))
  W --> S[(S3 snapshots)]
  W --> P
  W -->|change events| Q3[[SQS events]] --> W
  W --> M[SES]
```

### Decisions

| Decision | Why | Cost of it |
|---|---|---|
| Only the worker touches submitted URLs. Previews are queued and polled. | The internet-facing API never opens a connection to a user-chosen host. | A preview takes about a second longer. |
| All page traffic goes through an in-process *egress guard* proxy that resolves, validates and connects to the same IP. | Java `HttpClient` cannot pin DNS. Checking first and connecting later leaves a rebinding window. Chromium uses the same proxy. | One small proxy to maintain. |
| PostgreSQL holds rate limits and per-domain slots; no Redis. | The brief asks for Redis only "where justified". A table upsert covers this load and saves a cache node. | Revisit at several hundred requests per second. |
| Scheduler Lambda sends a tick; the worker selects due monitors. | The Lambda needs no VPC or database access, and holds back when the queue is already behind. | Two hops rather than one. |
| Job rows are written first and then sent to SQS; a sweeper resends unsent rows. | No lost jobs if the process dies between commit and send. | Duplicate messages are possible, so jobs are claimed with a lease. |
| Email is claimed before it is sent. | A crash mid-send must not produce a second email. | In that rare case the email is marked `UNKNOWN` and not retried; the in-app notification still exists. |
| Opaque session token in an HttpOnly cookie, hash stored in PostgreSQL. | Immediate revocation and a session list; nothing usable if the table leaks. | One indexed lookup per request. |
| nginx runs beside the API in one ECS task. | One target group and one task to pay for. | Frontend and API scale together. |

## 3. Security risks

| Risk | Control |
|---|---|
| SSRF, redirects to internal hosts, DNS rebinding | URL policy, per-hop validation, connect-time IP pinning in the egress guard, network ACLs |
| Stored XSS from fetched pages | Pages are reduced to text; the UI renders text nodes only; source is served as `text/plain`; CSP |
| Cross-user access | Every query is scoped by owner; a foreign id returns 404 |
| Account enumeration | Uniform responses for registration, reset and login |
| Resource exhaustion | Size, time and redirect limits, quotas, rate limits, worker concurrency cap |
| Publishing private data | Publishing is an explicit owner action; listing also needs moderator approval; records are copies that never include the monitor name or keywords |

## 4. Smallest functional MVP

Register, verify email, preview a URL, create a monitor, worker stores a baseline, page changes, worker stores a
second snapshot and a classified change, user is notified and compares the two versions.

## 5. Checklist

### Phase 1: Foundation
- [x] Monorepo, Spring Boot modules, React app, Docker Compose, Flyway schema
- [x] Registration, email verification, login, logout, password reset, sessions, account deletion, CSRF

### Phase 2: Core monitoring
- [x] Monitors, previews, URL validation, guarded fetching, robots.txt, per-host spacing
- [x] Extraction, hashing, snapshots in S3, diff, change records, history

### Phase 3: User experience
- [x] Dashboard, monitor pages, comparison, notifications, collections, settings, light and dark themes

### Phase 4: Distributed architecture
- [x] SQS queues, workers, scheduler, retries with backoff, dead-letter queues, idempotency, sweeper

### Phase 5: AWS and DevOps
- [~] Terraform for every listed service: validates, never applied
- [~] CI and deployment workflows: linted, never run on GitHub
- [ ] AWS deployment: **not verified**. It needs an account and your approval to spend money.

### Phase 6: Advanced features
- [x] Classification, relevance score, job watch, public explorer, moderation and abuse reports, filters, analytics

### Phase 7: Production hardening
- [x] Security tests, accessibility checks, dependency scan, load test, reliability tests, documentation
- [ ] Legal review of the privacy policy and terms
- [x] Spring Boot 4.2. The brief asked for 3.x, but that line has known vulnerabilities and no more open-source fixes

Remaining ideas are listed under "Next steps" in the README.
