# OrderDesk Benchmark

Generated: 2026-11-14T13:30:10.187579Z

Routing strategy: **BEST_PRICE**

Restart recovery: **3898 ms** to readiness, 0 ms recovery pass, 0 orders and 0 positions restored (measured by stopping the service and timing the restart)

## Order flow runs

| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | p50 ms | p95 ms | p99 ms | Max ms | Achieved sent/s | Achieved acks/s |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 500 | 30000 | 5295 | 4868 | 16.23% | 5 | 19597.41 | 68225.82 | 73039.06 | 73139.61 | 500.02 | 62.27 |

## Server-side ack latency (Micrometer `orderdesk.ack.latency`)

| Target (orders/s) | Count | p50 ms | p95 ms | p99 ms | Max ms | Mean ms |
|---:|---:|---:|---:|---:|---:|---:|
| 500 | 9991 | 6.16 | 15.07 | 39.71 | 214.14 | 8.54 |

## Rejections by reason

- 500 orders/s: {VENUE:REJECT=5}

## Fill distribution by venue

| Target (orders/s) | Venue | Fills | Venue rejects |
|---:|---|---:|---:|
| 500 | VENUE-A | 283 | 10 |
| 500 | VENUE-B | 8870 | 309 |

## Routing strategy comparison (50 orders/s, 10s each)

| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |
|---|---:|---:|---:|---|---:|

Ack latency is measured from the inbound FIX receive to the outbound ExecutionReport send.
