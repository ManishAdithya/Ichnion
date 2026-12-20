# Ichnion

**Know what changed, when it changed, and why it matters.**

Ichnion watches public web pages and keeps the evidence when they change: the old words, the new words, the moment it saw them,
and the page source. The name comes from the Greek for a track or footprint.

## The problem

Pages change without notice. A deadline moves, an eligibility rule loosens, a price rises, and the old version is gone. Tools that
compare raw HTML drown you in noise, and summaries ask you to trust them. Ichnion ignores markup, menus and counters, names the
kind of change, and always shows the text behind it.

> Applications close on January ~~20~~ **25**.
> **Deadline modified.** Previous: January 20. Current: January 25.

## Features

- Monitor any public page hourly to daily, with a preview first, a CSS selector and optional JavaScript rendering.
- Recognise deadline, eligibility, price, availability and policy changes with fixed, explainable rules. There is no AI involved.
- **Job watch**: graduation year, minimum CGPA, backlogs, deadline, skills and locations, each beside its source line. If the page
  is ambiguous, the raw change is shown instead.
- Timeline for every page and side-by-side comparison of any two versions.
- In-app and email notifications, with keywords, sensitivity and a minimum relevance score.
- Collections, dashboard, sessions, retention settings and account deletion.
- Share one change by link, or submit it to a moderated public explorer.

## Run it locally

You need Docker with about 4 GB of memory free for it. No AWS account.

```sh
cp .env.example .env          # set DB_PASSWORD to anything
docker compose up --build     # the first build takes several minutes
```

| Open | For |
|---|---|
| <http://localhost:8080> | Ichnion |
| <http://localhost:8025> | Mailpit, where every email arrives, including the one that confirms your account |
| <http://localhost:8090/docs> | API documentation |
| <http://localhost:8089/careers> | A practice page you can edit |

Watch it work:

1. Create an account and confirm it from Mailpit.
2. Add a monitor for `http://fixture.test:8089/careers`, the practice page as the worker sees it. Choose "Job or recruitment page".
3. Change the page, then choose **Check now**:

   ```sh
   curl -X PUT http://localhost:8089/careers -d '<h1>Graduate Engineer Programme</h1><p>Applications close on January 25.</p><p>Candidates may have up to two active backlogs.</p>'
   ```

Add `--profile observability` to the `up` command for Grafana (<http://localhost:3000>), Prometheus (<http://localhost:9091>) and
Jaeger (<http://localhost:16686>, with `OTEL_TRACING_ENABLED=true`).

Stop with `docker compose down`. Add `-v` to delete the database too.

### Develop

```sh
cd frontend && npm ci && npm run dev        # http://localhost:5173, using the API of the running stack
cd backend && mvn test                      # JDK 21 or later
```

## Design

The name comes from *ichnology*, the study of traces left in sediment, and the interface follows it. Versions are beds of rock and a
change is the trace pressed into one. The landing page and the dashboard draw those beds in 3D; on the dashboard they are your real
changes, as thick as their relevance and made of their category's rock. Each category has its own pattern as well as its own colour.

- Colours, type and motion are defined in `frontend/src/index.css`, the rock in `frontend/src/three/StrataCore.ts`.
- The 3D engine is a separate download. It draws only while something moves and the rock is on screen. Without WebGL the beds are flat.
- The operating system's "reduce motion" setting turns every animation off.
- Green and red are reserved for additions and removals.

## Architecture

```mermaid
flowchart LR
  B[Browser] --> N[nginx + React] --> A[Spring Boot API]
  A --> P[(PostgreSQL)]
  A --> I[[SQS interactive]] --> W[Worker]
  E[EventBridge] --> L[Lambda] --> J[[SQS jobs]] --> W
  W --> G[Egress guard] --> X((Public web))
  W --> S[(S3 snapshots)]
  W --> P
  W --> V[[SQS events]] --> W
  W --> M[SES]
```

The API never fetches a submitted address; only workers do, through a guard that checks the address it actually connects to. Jobs
can be delivered any number of times and take effect once. [More](docs/ARCHITECTURE.md).

| | |
|---|---|
| Frontend | React 19, TypeScript, Vite, Tailwind CSS, React Router, TanStack Query, Zustand, Recharts, Lucide, Three.js, Motion |
| Backend | Java 21, Spring Boot 4.2, Spring Security, JPA/Hibernate, Flyway, Jsoup, Playwright, AWS SDK v2 |
| Data | PostgreSQL 17, S3. No Redis: see [the reasoning](docs/ARCHITECTURE.md#decisions) |
| AWS | ECS Fargate, ECR, SQS, RDS, S3, Lambda, EventBridge Scheduler, SES, ALB, Secrets Manager, CloudWatch |
| Operations | Docker, Terraform, GitHub Actions, Micrometer, Prometheus, Grafana, OpenTelemetry, JSON logs |

```text
backend/common   engine (detection), net (safe fetching), model, aws, migrations
backend/api      HTTP API
backend/worker   scheduling, checks, notifications, retention
frontend         web interface
e2e              browser tests
infrastructure   terraform modules and environments, LocalStack setup
observability    Prometheus and Grafana configuration
scripts          practice site, local mail relay, load test
compose.server.yml   everything on one machine, with HTTPS and backups
docs             the details
```

## Settings

`.env.example` lists what you need locally. The services read these; Terraform sets them in AWS.

| Variable | Default | Meaning |
|---|---|---|
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | `localhost`, `5432`, `ichnion`, `ichnion`, none | Database |
| `ICHNION_BASE_URL` | `http://localhost:8080` | Public address. With `https://`, cookies become `Secure`. |
| `ICHNION_SNAPSHOT_BUCKET`, `ICHNION_{JOBS,INTERACTIVE,EVENTS}_QUEUE_URL` | none | S3 and SQS |
| `ICHNION_EMAIL_FROM` | `no-reply@ichnion.local` | A sender verified in SES |
| `ICHNION_ADMIN_EMAILS` | none | Moderators, separated by commas |
| `ICHNION_SMTP_HOST`, `_PORT`, `_USERNAME`, `_PASSWORD`, `_SECURITY` | none, `587`, none, none, `STARTTLS` | Send email through this server instead of SES |
| `ICHNION_STORAGE_DIRECTORY` | none | Keep page versions in this directory instead of S3 |
| `ICHNION_RENDER_ENABLED` | `false` | Allow headless Chromium |
| `ICHNION_WORKER_CONCURRENCY` | `4` | Jobs at once, per queue, per worker |
| `ICHNION_MONITORS_PER_USER`, `ICHNION_REQUESTS_PER_MINUTE` | `25`, `300` | Limits |
| `ICHNION_LOCAL_TICK` | `false` | Let the worker schedule itself. Local only. |
| `ICHNION_TRUSTED_HOSTS` | none | Hosts that skip address checks. Refused in production. |
| `OTEL_TRACING_ENABLED`, `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` | `false`, localhost | Traces |
| `LOG_FORMAT` | `ecs` | JSON log format |

AWS credentials come from the standard provider chain. Never put them in these files.

## Tests and CI

`mvn verify` in `backend`, `npm test` in `frontend`, and `npm test` in `e2e` against the running stack. [What they cover](docs/TESTING.md).

Every push runs Java tests per module, frontend lint, types, tests and build, image builds, the end-to-end tests, dependency scans,
and Terraform checks. **Deploy** is a separate workflow, started by hand. It signs in to AWS with OIDC and waits for a reviewer
before production, once you [add reviewers](docs/DEPLOYMENT.md#once-per-account) to that environment.

## Deploy, cost and security

- [Free hosting](docs/FREE_HOSTING.md): everything on one small machine, on AWS with sign-up credits or anywhere else.
- [Deployment](docs/DEPLOYMENT.md): Terraform, GitHub setup, runbook, removal. **No AWS deployment has been made or tested yet.**
- [Costs](docs/COSTS.md): about $65 a month for `dev` and $140 for `prod`, with assumptions and cheaper options.
- [Security](docs/SECURITY.md): SSRF defence, untrusted content, accounts and known gaps.
- [API](docs/API.md) and [database](docs/DATABASE.md).

## Known limitations

- A check sees what an anonymous visitor from the server's region sees, at that moment. History starts with the first check.
- Classification and job fields understand English only. Dates are quoted as written, not interpreted.
- Changes to images, PDFs, link targets and styling are not detected.
- Rendering blocks every request that is not a GET, so pages that load their content with POST stay empty.
- A `noindex` or terms-of-service restriction is not read. robots.txt is.
- The privacy policy and terms describe the software. Have them reviewed before opening a site to the public.

## Next steps

- Process SES bounces and complaints, and add one-click unsubscribe.
- Second sign-in factor and changing the account's email address.
- Detect changes to link targets. Webhook notifications.
