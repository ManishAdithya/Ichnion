# Security

Ichnion fetches addresses chosen by strangers and shows them text written by strangers. Those two facts shape most of this.

## Server-side request forgery

Four layers, each of which would have to fail:

1. **URL rules** (`UrlPolicy`, API and worker): only `http` and `https`, ports 80 and 443, real host names. No credentials,
   IP literals in any notation, single-label names or internal suffixes.
2. **Address rules** (`AddressPolicy`): every address a name resolves to must be public. Private, loopback, link-local,
   carrier-grade NAT, metadata, multicast, documentation and IPv4-embedding IPv6 ranges are refused.
3. **The egress guard** (`EgressGuard`): an in-process proxy that resolves a name once, checks it and connects to that same
   address. A name that changes its answer between check and connection (DNS rebinding) gains nothing. Java's client and
   Chromium both have the guard as their only route out, so redirects, scripts and sub-resources obey it too. TLS is end to
   end, so certificates are still checked against the real name.
4. **The network**: a network ACL denies the worker's subnets every private range except PostgreSQL. Workers accept no
   inbound connections. Metadata of the ECS task (169.254.170.2) cannot be blocked this way, so layers 1 to 3 cover it.

Also: redirects are followed by hand, at most 5, with every check repeated. Responses are limited to 2 MB after
decompression and 20 seconds in total. Each connection through the guard is capped at 20 MB.

`ICHNION_TRUSTED_HOSTS` skips these checks for the local fixture site. The application refuses to start with it under the
`prod` profile.

## Untrusted content

- Pages are reduced to text. The interface inserts it as text nodes and never as HTML.
- The stored source is offered only as a `text/plain` attachment with `nosniff` and a sandboxing policy.
- The site's Content-Security-Policy allows scripts from its own origin only, without inline exceptions.
- Emails are plain text.

## Accounts

- bcrypt through Spring's delegating encoder. At least 10 characters, at most 72 bytes.
- Sessions are random 256-bit tokens in an HttpOnly, SameSite=Lax cookie, with the `__Host-` prefix over HTTPS. The database
  holds only hashes. A password change or reset ends other sessions.
- Email links carry their token in the URL fragment, which is not sent to servers. Tokens work once, for 24 hours
  (confirmation) or 30 minutes (reset).
- Sign-in, registration and reset give the same answer whether or not an account exists. Sign-in also does the same password
  work, and account emails are sent after the response, so timing gives little away.
- Every query is scoped to the signed-in user. Someone else's id answers 404.
- Administrators come from `ICHNION_ADMIN_EMAILS`, and only once that address is confirmed. Removing an address from the list
  does not demote an existing administrator; change `users.role` for that.

## Being a good visitor

IchnionBot identifies itself, obeys robots.txt (including crawl-delay up to 60 seconds), spaces requests to a host by at least
2 seconds across all workers, and treats 401, 402, 403, 407, 451 and challenge pages as a final answer. It never submits forms.

## AWS

Encrypted storage, private bucket with TLS required, no public database, separate roles per task with only the actions they use.
The database password is created through write-only arguments, so it is not in Terraform state. GitHub Actions uses OIDC; no AWS
keys are stored. Actions are pinned to commit hashes.

## Dependencies

CI scans the resolved jars and npm packages on every push. On 20 December 2026 a scan of the backend (Spring Boot 4.2.1, Spring
Framework 7.1.1) found no known vulnerabilities.

## Known gaps

- Chromium runs without its own sandbox, which needs privileges Fargate does not grant. It runs as an unprivileged user, one
  page per process, behind the guard. Set `render_enabled = false` if you do not need it.
- The GitHub deploy role can manage IAM roles whose names start with the environment prefix. Treat permission to deploy as
  permission to administer that environment.
- There is no web application firewall and no second sign-in factor.
