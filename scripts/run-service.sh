#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

# Boot the Spring Boot service (FIX acceptor on :9876, REST/UI on :8080 by default).
exec ./gradlew --quiet :order-service:bootRun "$@"
