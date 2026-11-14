#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/blotter-ui"

if [ ! -d node_modules ]; then
  npm install
fi
exec npm run dev -- --host 0.0.0.0 --port "${ORDERDESK_UI_PORT:-5173}"
