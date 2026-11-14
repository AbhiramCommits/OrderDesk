# OrderDesk Benchmark

Generated: 2026-11-14T13:28:34.704076Z

Routing strategy: **BEST_PRICE**

Restart recovery: **3538 ms** to readiness, 0 ms recovery pass, 0 orders and 0 positions restored (measured by stopping the service and timing the restart)

## Order flow runs

| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | p50 ms | p95 ms | p99 ms | Max ms | Achieved sent/s | Achieved acks/s |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 100 | 6000 | 6000 | 5467 | 91.12% | 4 | 10.10 | 617.87 | 778.98 | 826.76 | 100.01 | 99.91 |

## Server-side ack latency (Micrometer `orderdesk.ack.latency`)

| Target (orders/s) | Count | p50 ms | p95 ms | p99 ms | Max ms | Mean ms |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 6050 | 6.68 | 13.50 | 22.94 | 126.74 | 8.17 |

## Rejections by reason

- 100 orders/s: {VENUE:REJECT=4}

## Fill distribution by venue

| Target (orders/s) | Venue | Fills | Venue rejects |
|---:|---|---:|---:|
| 100 | VENUE-A | 161 | 4 |
| 100 | VENUE-B | 5389 | 170 |

## Routing strategy comparison (50 orders/s, 10s each)

| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |
|---|---:|---:|---:|---|---:|

Ack latency is measured from the inbound FIX receive to the outbound ExecutionReport send.
