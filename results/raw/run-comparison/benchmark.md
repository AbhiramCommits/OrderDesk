# OrderDesk Benchmark

Generated: 2026-11-14T13:32:18.351004Z

Routing strategy: **BEST_PRICE**

Restart recovery: **4416 ms** to readiness, 0 ms recovery pass, 0 orders and 0 positions restored (measured by stopping the service and timing the restart)

## Order flow runs

| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | p50 ms | p95 ms | p99 ms | Max ms | Achieved sent/s | Achieved acks/s |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|

## Server-side ack latency (Micrometer `orderdesk.ack.latency`)

| Target (orders/s) | Count | p50 ms | p95 ms | p99 ms | Max ms | Mean ms |
|---:|---:|---:|---:|---:|---:|---:|

## Rejections by reason


## Fill distribution by venue

| Target (orders/s) | Venue | Fills | Venue rejects |
|---:|---|---:|---:|

## Routing strategy comparison (50 orders/s, 10s each)

| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |
|---|---:|---:|---:|---|---:|
| BEST_PRICE | 500 | 462 | 92.40% | {VENUE-A=15, VENUE-B=447} | 0 |
| LATENCY_WEIGHTED | 500 | 498 | 99.60% | {VENUE-A=483, VENUE-B=448} | 0 |

Ack latency is measured from the inbound FIX receive to the outbound ExecutionReport send.
