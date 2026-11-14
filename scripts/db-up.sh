#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if ! docker info >/dev/null 2>&1; then
  echo "Docker is not running. Start Docker Desktop and retry." >&2
  exit 1
fi

docker compose up -d postgres
echo "Waiting for PostgreSQL to become healthy..."
for i in $(seq 1 60); do
  status=$(docker inspect --format='{{.State.Health.Status}}' orderdesk-postgres 2>/dev/null || echo "starting")
  if [ "$status" = "healthy" ]; then
    echo "PostgreSQL is up on port ${ORDERDESK_DB_PORT:-5432} (db=orderdesk user=orderdesk)."
    exit 0
  fi
  sleep 1
done
echo "Timed out waiting for PostgreSQL." >&2
docker compose logs postgres >&2 || true
exit 1
