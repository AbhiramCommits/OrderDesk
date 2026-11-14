#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

# Boot the simulated exchange venues (VENUE-A/B/C FIX acceptors on :9901-:9903).
exec ./gradlew --quiet :exchange-sim:bootRun "$@"
