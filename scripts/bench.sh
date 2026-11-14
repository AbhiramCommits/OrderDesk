#!/usr/bin/env bash
# Runs the benchmark per load level, restarting the service between levels so
# every row measures that rate in isolation, then merges the real results.
set -euo pipefail
cd "$(dirname "$0")/.."

RATES="${RATES:-100,500,2000}"
DURATION="${DURATION:-60}"
DB_PORT="${ORDERDESK_DB_PORT:-5432}"
HTTP_PORT="${ORDERDESK_PORT:-8080}"
FIX_PORT="${ORDERDESK_FIX_PORT:-9876}"
SIM_PORT="${ORDERDESK_SIM_PORT:-8090}"
API="http://localhost:${HTTP_PORT}"
SIM="http://localhost:${SIM_PORT}"
RAW="results/raw"
STARTED_SIM=0

mkdir -p "$RAW"
rm -rf "$RAW"/run-*
rm -f "$RAW"/recovery.json

stop_service() {
  pkill -f "orderdesk-service.jar" 2>/dev/null || true
  sleep 2
}

wait_http() {
  local url="$1"
  for _ in $(seq 1 160); do
    if curl -sf "$url" >/dev/null 2>&1; then
      return 0
    fi
    sleep 0.25
  done
  return 1
}

if ! curl -sf "$SIM/api/venues" >/dev/null 2>&1; then
  echo "starting exchange-sim..."
  ORDERDESK_SIM_LOG_MESSAGES=false LOGGING_LEVEL_COM_ORDERDESK=WARN LOGGING_LEVEL_QUICKFIX=WARN \
    nohup java -jar exchange-sim/build/libs/orderdesk-exchange-sim.jar --server.port="$SIM_PORT" \
    > /tmp/orderdesk-sim.log 2>&1 &
  STARTED_SIM=1
  wait_http "$SIM/api/venues" || { echo "exchange-sim did not start" >&2; exit 1; }
fi

truncate_orders() {
  docker compose exec -T postgres psql -U orderdesk -d orderdesk \
    -c "TRUNCATE order_audit, executions, processed_fix_messages, positions, orders;" >/dev/null 2>&1 || true
}

start_service() {
  local start_ms end_ms
  start_ms=$(python3 -c 'import time; print(int(time.time()*1000))')
  ORDERDESK_DB_PORT="$DB_PORT" ORDERDESK_PORT="$HTTP_PORT" ORDERDESK_FIX_PORT="$FIX_PORT" \
    ORDERDESK_FIX_LOG_MESSAGES=false LOGGING_LEVEL_COM_ORDERDESK=WARN LOGGING_LEVEL_QUICKFIX=WARN \
    nohup java -jar order-service/build/libs/orderdesk-service.jar \
    > /tmp/orderdesk-bench-service.log 2>&1 &
  wait_http "$API/api/health" || { echo "order-service did not start" >&2; exit 1; }
  end_ms=$(python3 -c 'import time; print(int(time.time()*1000))')
  echo $((end_ms - start_ms))
}

capture_recovery() {
  local ready_ms="$1"
  curl -sf "$API/api/recovery/status" | python3 -c "
import json, sys
body = json.load(sys.stdin)
body['readyMs'] = int(sys.argv[1])
print(json.dumps(body))
" "$ready_ms" > "$RAW/recovery.json"
}

echo "building service, simulator and bench..."
./gradlew --quiet :order-service:bootJar :exchange-sim:bootJar :tools:bench:classes

stop_service
truncate_orders

first=1
for rate in ${RATES//,/ }; do
  ready=$(start_service)
  echo "service ready in ${ready}ms; running ${rate} orders/sec for ${DURATION}s"
  ./gradlew --quiet bench -PbenchArgs="--api=${API} --sim-api=${SIM} --rates=${rate} --duration=${DURATION} --comparison=false --recovery-ms=${ready} --output=${RAW}/run-${rate}"
  if [ "$rate" = "500" ] || [ "$first" = "1" ]; then
    capture_recovery "$ready"
    first=0
  fi
  stop_service
done

# Routing comparison against a clean service.
ready=$(start_service)
echo "service ready in ${ready}ms; running routing comparison"
./gradlew --quiet bench -PbenchArgs="--api=${API} --sim-api=${SIM} --rates= --duration=10 --comparison=true --recovery-ms=${ready} --output=${RAW}/run-comparison"
stop_service

python3 tools/merge_benchmark.py results "$RAW"

if [ "$STARTED_SIM" = "1" ]; then
  pkill -f "orderdesk-exchange-sim.jar" 2>/dev/null || true
fi
