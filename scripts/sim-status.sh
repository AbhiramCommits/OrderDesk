#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

PORT="${ORDERDESK_SIM_PORT:-8090}"
echo "Exchange simulator status: $(curl -fsS "http://localhost:${PORT}/actuator/health" || echo 'not running')"
