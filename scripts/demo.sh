#!/usr/bin/env bash
# One-command demo: starts Postgres, exchange-sim and order-service, drives a
# scripted order flow through the REST blotter path, and prints orders/positions.
set -euo pipefail
cd "$(dirname "$0")/.."

HTTP_PORT="${ORDERDESK_PORT:-8080}"
DB_PORT="${ORDERDESK_DB_PORT:-5432}"
SIM_PORT="${ORDERDESK_SIM_PORT:-8090}"
FIX_PORT="${ORDERDESK_FIX_PORT:-9876}"
API="http://localhost:${HTTP_PORT}"
SIM="http://localhost:${SIM_PORT}"
STARTED_SIM=0
STARTED_SERVICE=0

cleanup_on_error() {
  if [ "$STARTED_SERVICE" = "1" ]; then pkill -f "orderdesk-service.jar" 2>/dev/null || true; fi
  if [ "$STARTED_SIM" = "1" ]; then pkill -f "orderdesk-exchange-sim.jar" 2>/dev/null || true; fi
}
trap cleanup_on_error ERR

wait_http() {
  local url="$1"
  for _ in $(seq 1 200); do
    if curl -sf "$url" >/dev/null 2>&1; then return 0; fi
    sleep 0.25
  done
  return 1
}

echo "== building service, exchange-sim and blotter UI"
./gradlew --quiet :order-service:bootJar :exchange-sim:bootJar

echo "== starting PostgreSQL"
if ! ORDERDESK_DB_PORT="$DB_PORT" scripts/db-up.sh >/dev/null 2>&1; then
  echo "PostgreSQL is already reachable (or Docker is unavailable); continuing."
fi

if ! curl -sf "$SIM/api/venues" >/dev/null 2>&1; then
  echo "== starting exchange-sim on FIX ports 9901-9903"
  ORDERDESK_SIM_PORT="$SIM_PORT" nohup java -jar exchange-sim/build/libs/orderdesk-exchange-sim.jar \
    --server.port="$SIM_PORT" > /tmp/orderdesk-demo-sim.log 2>&1 &
  STARTED_SIM=1
  wait_http "$SIM/api/venues" || { echo "exchange-sim did not start"; exit 1; }
else
  echo "== exchange-sim already running"
fi

if ! curl -sf "$API/api/health" >/dev/null 2>&1; then
  echo "== starting order-service on port ${HTTP_PORT} (FIX ${FIX_PORT})"
  ORDERDESK_DB_PORT="$DB_PORT" ORDERDESK_PORT="$HTTP_PORT" ORDERDESK_FIX_PORT="$FIX_PORT" \
    nohup java -jar order-service/build/libs/orderdesk-service.jar \
    > /tmp/orderdesk-demo-service.log 2>&1 &
  STARTED_SERVICE=1
  wait_http "$API/api/health" || { echo "order-service did not start"; exit 1; }
else
  echo "== order-service already running"
fi

echo "== waiting for FIX venue sessions"
for _ in $(seq 1 60); do
  if curl -sf "$API/api/venues" | python3 -c '
import json, sys
venues = json.load(sys.stdin)
sys.exit(0 if venues and all(v["sessionUp"] for v in venues) else 1)
'; then break; fi
  sleep 0.5
done

echo "== provisioning demo risk limits for account DEMO"
docker compose exec -T postgres psql -U orderdesk -d orderdesk -c "
INSERT INTO risk_limits (account, symbol, max_order_notional, max_position_qty, max_order_qty,
                         fat_finger_bps, enabled)
VALUES ('DEMO', NULL, 1000000, 100000, 1000, 300, TRUE)
ON CONFLICT (account, COALESCE(symbol, '*')) DO UPDATE
   SET max_order_notional = EXCLUDED.max_order_notional,
       max_position_qty = EXCLUDED.max_position_qty,
       max_order_qty = EXCLUDED.max_order_qty,
       fat_finger_bps = EXCLUDED.fat_finger_bps,
       enabled = EXCLUDED.enabled;" >/dev/null 2>&1 || true

echo "== FIX 4.4 order through scripts/send-order.sh"
ORDERDESK_FIX_PORT="$FIX_PORT" scripts/send-order.sh --qty 100 --price 100.05 \
  --client-order-id "CO-DEMO-FIX-$(date +%H%M%S)" --wait 2 2>&1 | grep -E "OUT D:|IN  8:|state:" | head -12 || true

python3 scripts/demo.py "$API"

echo
echo "== stack is running"
echo "   blotter:   ${API}/"
echo "   metrics:   ${API}/actuator/prometheus"
echo "   service log: /tmp/orderdesk-demo-service.log"
echo "   sim log:     /tmp/orderdesk-demo-sim.log"
