#!/usr/bin/env bash
# Send a FIX 4.4 NewOrderSingle (or cancel/replace) to the OrderDesk gateway.
# Usage examples:
#   scripts/send-order.sh
#   scripts/send-order.sh --qty 500 --price 100.05
#   scripts/send-order.sh --action cancel --orig-client-order-id CO-ABC123
#   scripts/send-order.sh --action replace --orig-client-order-id CO-ABC123 --qty 200 --price 100.02
set -euo pipefail
cd "$(dirname "$0")/.."
exec python3 scripts/send_order.py --port "${ORDERDESK_FIX_PORT:-9876}" "$@"
