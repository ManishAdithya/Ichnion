# Testing

Nothing depends on a live website. Tests use a fixture site whose pages they edit.

| Layer | Command | Needs |
|---|---|---|
| Unit and network security | `cd backend && mvn test` | JDK 21 or later |
| Integration | `cd backend && mvn verify` | Docker. Starts PostgreSQL and LocalStack. |
| Frontend | `cd frontend && npm ci && npm run lint && npm run typecheck && npm test` | Node 24 |
| Scheduler Lambda | `python -m unittest test_scheduler` in `infrastructure/terraform/modules/pipeline/lambda` | Python 3 |
| End to end | `cd e2e && npm ci && npx playwright install chromium && npm test` | The Compose stack running |
| Terraform | `terraform fmt -check -recursive`, then `validate` and `test` in each environment. `test` simulates AWS. | Terraform |
| Load | `node scripts/load-test.mjs` | The Compose stack, with `ICHNION_REQUESTS_PER_MINUTE` raised |

To use an installed browser for the end-to-end tests, set `BROWSER_CHANNEL=chrome` or `msedge` and skip the install step.
All test browsers share one address, so start the stack with `ICHNION_REQUESTS_PER_MINUTE=5000` for these tests. Repeated runs can
also meet the limit of 10 registrations per hour. Clear it with
`docker compose exec postgres psql -U ichnion -c "truncate rate_limits"`.

## What is covered

- **URL and address rules**: 80 cases, including decimal, octal and hexadecimal IPs, IPv6, credentials and internal names.
- **Fetching through the real guard**: redirects to internal addresses, mixed DNS answers, DNS rebinding, direct requests to the
  guard, oversized and compressed bodies, slow bodies, redirect loops, robots.txt, 401/402/403/429/5xx.
- **Detection**: normalisation, hashing, a randomised check that a diff always rebuilds both versions, two unrelated pages of
  maximum size, classification, job fields, conflicting fields, scoring, sensitivity.
- **Worker**: baseline to email, six simultaneous deliveries of the same job, event and email, lost leases, concurrent
  schedulers, retries, suspension, selector changes, flip-flopping pages, the sweeper, retention, lost files.
- **API**: the account lifecycle, CSRF, brute force, another user's data on every kind of resource, invalid input, moderation.
- **End to end**: sign-up to shared change, a hostile page, JavaScript rendering that tries to reach the metadata address, and
  WCAG 2.1 AA checks (axe) of every page on a phone-sized screen in both themes.

## Checked by hand

On 20 December 2026, against the local stack: a message that cannot be read reached the dead-letter queue after five deliveries,
and a job left behind by a killed worker was finished by the next one with a single change and a single notification despite
three extra deliveries.

Load, on a laptop with the whole stack in Docker, 20 concurrent clients and an account with 25 monitors, 20,000 checks and 5,000
changes:

| Path | Requests/s | Median | 95th percentile |
|---|---|---|---|
| `/api/me` | 1,555 | 12 ms | 22 ms |
| `/api/monitors` | 733 | 26 ms | 40 ms |
| `/api/changes` | 647 | 29 ms | 44 ms |
| `/api/changes?q=after` (text search) | 72 | 280 ms | 368 ms |
| `/api/dashboard` | 195 | 99 ms | 148 ms |
| `/api/public/changes` (empty) | 2,505 | 8 ms | 11 ms |

Use these to spot regressions. They do not predict AWS. An earlier run failed after about 28,000 requests, most likely because nginx
opened a new connection to the API each time and ran out of ports; it now reuses them.

## Not covered

AWS itself, IAM policies, and Safari and Firefox.
