#!/usr/bin/env bash
# Prepares and starts Ichnion on this Linux machine. Safe to run again: it keeps an existing .env.server.
set -euo pipefail
cd "$(dirname "$0")/.."

command -v docker > /dev/null && docker compose version > /dev/null || {
  echo "Docker with the Compose plugin is needed: https://docs.docker.com/engine/install/"; exit 1; }

if [ ! -f .env.server ]; then
  ip=$(curl -fsS4 https://checkip.amazonaws.com)
  # sslip.io resolves 1-2-3-4.sslip.io to 1.2.3.4, which is enough to get a real certificate without buying a domain.
  default_domain="${ip//./-}.sslip.io"
  read -rp "Domain that points at this machine [$default_domain]: " domain
  read -rp "Administrator's email address: " admin
  read -rp "SMTP server, for example smtp.gmail.com: " smtp_host
  read -rp "SMTP username: " smtp_user
  read -rsp "SMTP password (for Gmail, an app password): " smtp_password; echo
  read -rp "Send email from [$smtp_user]: " from
  umask 077
  cat > .env.server <<EOF
SITE_DOMAIN=${domain:-$default_domain}
COMPOSE_PROFILES=local-queue
DB_PASSWORD=$(head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')
ICHNION_ADMIN_EMAILS=$admin
ICHNION_EMAIL_FROM=${from:-$smtp_user}
ICHNION_SMTP_HOST=$smtp_host
ICHNION_SMTP_USERNAME=$smtp_user
ICHNION_SMTP_PASSWORD='$smtp_password'
ICHNION_STORAGE_DIRECTORY=/data
ICHNION_LOCAL_TICK=true
# The local queue ignores credentials, but the AWS library insists on having some.
AWS_ENDPOINT_URL=http://queue:9324
AWS_ACCESS_KEY_ID=local
AWS_SECRET_ACCESS_KEY=local
ICHNION_JOBS_QUEUE_URL=http://queue:9324/000000000000/ichnion-jobs
ICHNION_INTERACTIVE_QUEUE_URL=http://queue:9324/000000000000/ichnion-interactive
ICHNION_EVENTS_QUEUE_URL=http://queue:9324/000000000000/ichnion-events
EOF
fi
mkdir -p backups
docker compose -f compose.server.yml --env-file .env.server pull
docker compose -f compose.server.yml --env-file .env.server up -d --wait
echo "Ichnion is running at https://$(grep ^SITE_DOMAIN= .env.server | cut -d= -f2)"
