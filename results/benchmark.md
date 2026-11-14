# OrderDesk Benchmark

Generated: 2026-11-14T13:32:20.963639+00:00

Routing strategy: **BEST_PRICE**

Restart recovery: **3898 ms** to readiness, 41 ms recovery pass, 445 orders and 1 positions restored (measured by stopping the service and timing the restart)

Each load level runs against a freshly restarted service, so the tables are independent.

## Order flow runs

| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | p50 ms | p95 ms | p99 ms | Max ms | Achieved sent/s | Achieved acks/s |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 100 | 6000 | 6000 | 5467 | 91.12% | 4 | 10.10 | 617.87 | 778.98 | 826.76 | 100.01 | 99.91 |
| 500 | 30000 | 5295 | 4868 | 16.23% | 5 | 19597.41 | 68225.82 | 73039.06 | 73139.61 | 500.02 | 62.27 |
| 2000 | 120000 | 3212 | 2980 | 2.48% | 2 | 38492.14 | 78010.33 | 80933.53 | 80946.75 | 2000.00 | 37.76 |

## Server-side ack latency (Micrometer `orderdesk.ack.latency`)

| Target (orders/s) | Count | p50 ms | p95 ms | p99 ms | Max ms | Mean ms |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 6050 | 6.68 | 13.50 | 22.94 | 126.74 | 8.17 |
| 500 | 9991 | 6.16 | 15.07 | 39.71 | 214.14 | 8.54 |
| 2000 | 9105 | 7.21 | 14.02 | 27.13 | 193.51 | 9.39 |

## Rejections by reason

- 100 orders/s: VENUE:REJECT=4
- 500 orders/s: VENUE:REJECT=5
- 2000 orders/s: VENUE:REJECT=2

## Fill distribution by venue

| Target (orders/s) | Venue | Fills | Venue rejects |
|---:|---|---:|---:|
| 100 | VENUE-A | 161 | 4 |
| 100 | VENUE-B | 5389 | 170 |
| 500 | VENUE-A | 283 | 10 |
| 500 | VENUE-B | 8870 | 309 |
| 2000 | VENUE-A | 268 | 7 |
| 2000 | VENUE-B | 8081 | 293 |

## Routing strategy comparison (50 orders/s, 10s each)

| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |
|---|---:|---:|---:|---|---:|
| BEST_PRICE | 500 | 462 | 92.40% | {'VENUE-A': 15, 'VENUE-B': 447} | 0 |
| LATENCY_WEIGHTED | 500 | 498 | 99.60% | {'VENUE-A': 483, 'VENUE-B': 448} | 0 |

Ack latency is measured from the inbound FIX receive to the outbound ExecutionReport send. Each rate targets the service after a fresh restart.
