# OrderDesk Benchmark

Generated: 2026-11-14T13:31:46.520606Z

Routing strategy: **BEST_PRICE**

Restart recovery: **4111 ms** to readiness, 0 ms recovery pass, 0 orders and 0 positions restored (measured by stopping the service and timing the restart)

## Order flow runs

| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | p50 ms | p95 ms | p99 ms | Max ms | Achieved sent/s | Achieved acks/s |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 2000 | 120000 | 3212 | 2980 | 2.48% | 2 | 38492.14 | 78010.33 | 80933.53 | 80946.75 | 2000.00 | 37.76 |

## Server-side ack latency (Micrometer `orderdesk.ack.latency`)

| Target (orders/s) | Count | p50 ms | p95 ms | p99 ms | Max ms | Mean ms |
|---:|---:|---:|---:|---:|---:|---:|
| 2000 | 9105 | 7.21 | 14.02 | 27.13 | 193.51 | 9.39 |

## Rejections by reason

- 2000 orders/s: {VENUE:REJECT=2}

## Fill distribution by venue

| Target (orders/s) | Venue | Fills | Venue rejects |
|---:|---|---:|---:|
| 2000 | VENUE-A | 268 | 7 |
| 2000 | VENUE-B | 8081 | 293 |

## Routing strategy comparison (50 orders/s, 10s each)

| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |
|---|---:|---:|---:|---|---:|

Ack latency is measured from the inbound FIX receive to the outbound ExecutionReport send.
