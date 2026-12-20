# API

JSON over HTTPS under `/api`. Run the local stack and open <http://localhost:8090/docs> for the generated OpenAPI
documentation, or <http://localhost:8090/api-docs> for the document itself. Both are disabled in production.

## Conventions

- **Session**: an HttpOnly cookie set by `POST /api/auth/login`.
- **CSRF**: send the value of the `XSRF-TOKEN` cookie in an `X-XSRF-TOKEN` header with every request that is not a GET.
  `GET /api/auth/csrf` sets the cookie.
- **Errors** are RFC 9457 problems: `{"status": 400, "code": "SELECTOR_INVALID", "detail": "…", "fields": {…}, "correlationId": "…"}`.
  `code` is stable. `fields` is present for validation errors.
- **Not yours** and **does not exist** both answer 404.
- **Pages** look like `{"items": […], "total": 42, "page": 0, "size": 25}`. `size` is at most 100.
- **Correlation**: every response has `X-Correlation-Id`. The same id appears in the job, its messages and the logs.

## Endpoints

| Method and path | Purpose |
|---|---|
| `POST /auth/register`, `/verify-email`, `/resend-verification` | Create and confirm an account |
| `POST /auth/login`, `/logout`, `/forgot-password`, `/reset-password` | Sessions and recovery |
| `GET, PUT /me` · `POST /me/password` · `POST /me/delete` | Profile, password, account deletion |
| `GET /me/sessions` · `DELETE /me/sessions/{id}` | Signed-in devices |
| `GET /config` | Server limits (public) |
| `POST /previews` · `GET /previews/{id}` | Read a page once; poll for the result |
| `GET, POST /monitors` · `GET, PUT, DELETE /monitors/{id}` | Monitors. Filters: `q`, `status`, `collection` |
| `POST /monitors/{id}/pause`, `/resume`, `/check` | Control a monitor |
| `GET /monitors/{id}/snapshots`, `/jobs` | Stored versions, recent checks |
| `GET /changes` · `GET /changes/{id}` | Filters: `monitor`, `category`, `q`, `from`, `to`, `significantOnly` |
| `GET /compare?from=&to=` | Line and word differences between any two versions of one page |
| `GET /snapshots/{id}/source` | The page as received, as a text download |
| `GET, PUT, DELETE /changes/{id}/share` | Publish or withdraw one change |
| `GET /dashboard?days=30` | Totals and daily counts |
| `GET /notifications`, `/notifications/unread-count` · `POST /notifications/{id}/read`, `/{id}/unread`, `/read-all` | Notifications |
| `GET, POST /collections` · `GET, PUT, DELETE /collections/{id}` · `PUT, DELETE /collections/{id}/monitors/{monitorId}` | Collections |
| `GET /public/changes` · `GET /public/changes/{slug}` · `POST /public/changes/{slug}/report` | Public explorer, no account needed |
| `GET /admin/records/pending` · `POST /admin/records/{id}/review` · `GET /admin/reports` · `POST /admin/reports/{id}/resolve` | Moderation, administrators only |

## Limits

| Limit | Default |
|---|---|
| All requests, per address | 300 per minute |
| Sign-in attempts | 10 per account and 30 per address, every 15 minutes |
| Account emails | 5 per address per hour |
| Previews | 30 per hour |
| Checks on demand | 10 per hour |
| Monitors, collections | 25 and 20 per account |

Exceeding one answers `429` with code `RATE_LIMITED`.

## Reasons a page cannot be read

`INVALID_URL`, `BLOCKED_DESTINATION`, `DNS_FAILURE`, `ROBOTS_DISALLOWED`, `ROBOTS_UNAVAILABLE`, `ACCESS_RESTRICTED`, `NOT_FOUND`,
`HTTP_ERROR`, `SERVER_ERROR`, `RATE_LIMITED`, `TIMEOUT`, `CONNECTION_FAILED`, `TOO_MANY_REDIRECTS`, `RESPONSE_TOO_LARGE`,
`UNSUPPORTED_CONTENT`, `SELECTOR_INVALID`, `SELECTOR_NOT_FOUND`, `EMPTY_CONTENT`, `RENDER_UNAVAILABLE`, `RENDER_FAILED`.
