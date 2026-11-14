# OrderDesk

OrderDesk is a real-time order execution and trading-workflow service with a trader-facing
blotter. It accepts FIX 4.4 order flow (new / cancel / replace), drives every order through a
persisted order-state machine that survives restarts, applies pre-trade risk checks in the order
path, routes child orders across simulated venues, reconciles fills into positions and realized /
unrealized P&L, exposes the whole lifecycle through a React blotter with manual cancel/amend and a
complete audit trail, and publishes order-ack latency and reject metrics to Prometheus.

Correctness is exercised by table-driven state-machine tests, risk and router unit tests,
Testcontainers-based integration tests against an in-process exchange simulator, and a measured
FIX benchmark harness.

---

## Architecture

```mermaid
flowchart LR
  subgraph Clients
    FIXC[FIX 4.4 client]
    UI[React blotter]
  end

  FIXC -->|35=D / F / G| GW[order-service<br/>QuickFIX/J acceptor]
  UI -->|REST| API[order-service<br/>REST + SSE]
  GW --> SM[Order state machine<br/>persisted + audited]
  API --> SM
  SM --> RISK[Pre-trade risk engine]
  RISK --> ROUTER[Smart order router]
  ROUTER --> INIT[FIX venue initiators]
  INIT -->|35=D / F / G| SIM[exchange-sim<br/>VENUE-A / B / C]
  SIM -->|35=8 / 35=9| INIT
  INIT --> SM
  SM --> PG[(PostgreSQL 16)]
  SM --> POS[Positions and P&L]
  POS --> API
  SM --> SSE[SSE broadcaster] --> UI
  SM --> MET[Micrometer / Prometheus]
```

### Modules

| Module | Responsibility |
|---|---|
| `order-core` | Pure Java domain: enums and immutable records, the order-state machine with fill arithmetic, the ordered pre-trade risk engine, smart-order-routing strategies and position/P&L math. No Spring, no I/O. |
| `order-service` | Spring Boot application: FIX 4.4 acceptor for clients, FIX initiators to venues, JDBC repositories, transactional order service, idempotency and restart recovery, REST/SSE API, Micrometer metrics and the bundled blotter. |
| `exchange-sim` | Standalone Spring Boot app that runs N FIX 4.4 acceptor venues driven entirely by `venues.yml`: ack latency, fill probability, partial fills, reject rate, price offset, capacity and a simulated fill delay. |
| `blotter-ui` | Vite + React + TypeScript (strict) trader UI: virtualized order blotter, order ticket, order-detail drawer with executions/audit and cancel/amend, positions/P&L, risk panel and a health bar. |
| `tools/bench` | FIX benchmark harness that drives configurable order rates through the gateway and writes `results/benchmark.json` / `benchmark.md`. |

### Order state machine

```mermaid
stateDiagram-v2
  [*] --> NEW
  NEW --> PENDING_NEW: SUBMIT
  NEW --> REJECTED: REJECT (risk)
  PENDING_NEW --> WORKING: ACK
  PENDING_NEW --> REJECTED: REJECT
  PENDING_NEW --> EXPIRED: EXPIRE
  WORKING --> PARTIALLY_FILLED: PARTIAL_FILL
  WORKING --> FILLED: FILL
  WORKING --> PENDING_CANCEL: CANCEL_REQUEST
  PENDING_CANCEL --> CANCELED: CANCEL_ACK
  PENDING_CANCEL --> WORKING: CANCEL_REJECT
  PENDING_CANCEL --> PARTIALLY_FILLED: CANCEL_REJECT (with fills)
  PENDING_CANCEL --> PARTIALLY_FILLED: PARTIAL_FILL (race)
  PENDING_CANCEL --> FILLED: FILL (race)
  WORKING --> PENDING_REPLACE: REPLACE_REQUEST
  PARTIALLY_FILLED --> PENDING_REPLACE: REPLACE_REQUEST
  PENDING_REPLACE --> WORKING: REPLACE_ACK
  PENDING_REPLACE --> PARTIALLY_FILLED: REPLACE_ACK (with fills)
  PENDING_REPLACE --> WORKING: REPLACE_REJECT
  PENDING_REPLACE --> FILLED: FILL (race)
  PARTIALLY_FILLED --> PARTIALLY_FILLED: PARTIAL_FILL
  PARTIALLY_FILLED --> FILLED: FILL
  PARTIALLY_FILLED --> PENDING_CANCEL: CANCEL_REQUEST
  PARTIALLY_FILLED --> EXPIRED: EXPIRE
  WORKING --> EXPIRED: EXPIRE
  FILLED --> [*]
  CANCELED --> [*]
  REJECTED --> [*]
  EXPIRED --> [*]
```

The machine is table-driven. Every legal transition returns a new immutable `Order` snapshot;
illegal transitions return `applied=false` with a reason instead of being silently dropped.
`cumQty`, `leavesQty` and the volume-weighted `avgPx` are recomputed on every fill, and an overfill
is rejected before state changes. Each transition writes one `order_audit` row inside the same
database transaction that updates the order with an optimistic `version` guard.

### FIX 4.4 messages and tag mappings

| MsgType | Message | Direction | Tags mapped to the domain |
|---|---|---|---|
| `D` | NewOrderSingle | client → order-service | 11 ClOrdID, 1 Account, 55 Symbol, 54 Side, 40 OrdType, 59 TimeInForce, 38 OrderQty, 44 Price |
| `F` | OrderCancelRequest | client → order-service | 11 ClOrdID, 41 OrigClOrdID, 55 Symbol, 54 Side, 38 OrderQty |
| `G` | OrderCancelReplaceRequest | client → order-service | 11 ClOrdID, 41 OrigClOrdID, 38 new Qty, 44 new Price |
| `8` | ExecutionReport | order-service → client / venue → order-service | 37 OrderID, 17 ExecID, 150 ExecType, 39 OrdStatus, 151 LeavesQty, 14 CumQty, 6 AvgPx, 32 LastQty, 31 LastPx, 58 Text, 60 TransactTime |
| `9` | OrderCancelReject | order-service → client / venue → order-service | 37 OrderID, 11 ClOrdID, 41 OrigClOrdID, 39 OrdStatus, 434 CxlRejResponseTo, 102 CxlRejReason, 58 Text |
| `A/0/5` | Logon / Heartbeat / Logout | both | session administration handled by QuickFIX/J |

Validation failures and illegal transitions become business rejects (`35=8` with text in tag 58,
or `35=9` for cancel/replace), never session disconnects. FIX message stores and sequence numbers
live under `orderdesk.data-dir/fix` so sessions resume after restart. `orderdesk.fix.log-messages`
controls the screen log of inbound/outbound FIX traffic.

### Pre-trade risk checks (fixed order, first rejection wins)

1. **Order size** — max order quantity and max order notional per account/symbol, plus the
   account's enabled flag.
2. **Projected position** — current net position + signed working leaves + this order, against
   `max_position_qty`.
3. **Fat finger** — limit price more than `fat_finger_bps` from the configured reference/mark price.
4. **Duplicate / self-cross** — an identical account/symbol/side/qty/price inside the duplicate
   window, or an opposite working order whose limit crosses this one.
5. **Kill switch** — global and per-account switches.

Every rejection is a typed `RiskRejectReason`, mapped to FIX tag 58 text such as
`RISK_REJECT MAX_ORDER_QTY: order quantity exceeds limit - qty 3000 > max 1000.0000`, persisted on
the order, and counted by reason in Micrometer and the risk panel.

### Smart order routing

`BestPriceRouter` sweeps venues from best price to worst, respecting the limit price and each
venue's advertised capacity. `LatencyWeightedSplitRouter` allocates in proportion to
`capacity × (1 − rejectRate) × 1,000,000 / latencyMicros`. Both sit behind `SmartOrderRouter` and
are selected by config or hot-switched via `POST /api/router/strategy`. When a venue rejects a
child slice, `VenueExecutionHandler` asks the router to re-route that slice's unfilled remainder,
excluding the failed venue.

---

## How to run

### Prerequisites

- Docker with Compose v2
- Java 17+ (Gradle provisions the Java 17 toolchain via the Foojay resolver)
- Node.js 20+ and npm (for the blotter)
- Python 3 (for `send-order.sh` and the demo script)

### One-command demo

```bash
./scripts/demo.sh
```

It builds the service, simulator and UI, starts Postgres and exchange-sim, starts order-service,
provisions risk limits for the `DEMO` account, sends a FIX order, then runs a scripted REST flow
(new + multi-venue fill, amend, cancel, max-quantity risk reject, global kill switch) and prints
the resulting orders, executions, audit trails and positions. The stack is left running at
<http://localhost:8080>.

### Manual stack

```bash
scripts/db-up.sh          # PostgreSQL 16 on :5432 (db/user/password = orderdesk)
scripts/run-sim.sh        # VENUE-A :9901, VENUE-B :9902, VENUE-C :9903
scripts/run-service.sh    # REST/UI :8080, FIX acceptor :9876
scripts/run-ui.sh         # optional Vite dev server :5173 with /api proxy
```

The built UI is copied into `order-service/src/main/resources/static` by Gradle, so
<http://localhost:8080> serves API + blotter from one process.

If 5432 or 8080 is already in use, override ports:

```bash
ORDERDESK_DB_PORT=15432 scripts/db-up.sh
ORDERDESK_DB_PORT=15432 ORDERDESK_PORT=18080 scripts/run-service.sh
ORDERDESK_PORT=18080 scripts/demo.sh
```

Send FIX orders by hand (prints every inbound ExecutionReport):

```bash
scripts/send-order.sh --qty 100 --price 100.05
scripts/send-order.sh --action cancel  --orig-client-order-id CO-ABC123
scripts/send-order.sh --action replace --orig-client-order-id CO-ABC123 --qty 80 --price 100.02
```

### Tests

```bash
./gradlew test                    # unit + Testcontainers integration tests
./gradlew writeTestSummary writeCoverage
cd blotter-ui
npm ci
npm run typecheck && npm run lint && npm test && npm run build
```

Integration tests start PostgreSQL in Testcontainers and the real exchange-sim venue acceptors
in-process on ports 19901–19904, so the FIX path is exercised end to end.

### Benchmark

```bash
# assumes db-up, run-sim and a reachable API; scripts/bench.sh manages the service itself
ORDERDESK_PORT=8080 ORDERDESK_DB_PORT=5432 ORDERDESK_SIM_PORT=8090 ./scripts/bench.sh
```

`scripts/bench.sh` restarts the service before each load level, runs 100, 500 and 2000 orders/sec
for 60 seconds, runs a 50 orders/sec routing comparison, and merges the real measurements into
`results/benchmark.json` and `results/benchmark.md`. The service and simulator are started with
FIX screen logging disabled for the run; the demo keeps it on.

### Metrics

- Prometheus scrape endpoint: <http://localhost:8080/actuator/prometheus>
- Human-readable summary used by the blotter health bar: `/api/metrics/summary`
- Scrape config: `monitoring/prometheus.yml`
- Alert rules: `monitoring/alerts.yml` (reject-rate spike, ack p99 breach, FIX session down)

Meters:

| Meter | Type | Tags / meaning |
|---|---|---|
| `orderdesk.ack.latency` | Timer | `venue`, `orderType`; inbound FIX receive → outbound ExecutionReport send |
| `orderdesk.risk.check.latency` | Timer | pre-trade evaluation latency |
| `orderdesk.orders.rejected` | Counter | `reason` (typed risk reason) |
| `orderdesk.executions` | Counter | `venue`, `execType` |
| `orderdesk.orders.working` | Gauge | live orders in the working index |
| `orderdesk.fix.session.up` | Gauge | `venue`; 1 when the FIX session is logged on |
| `orderdesk.recovery.orders.restored` | Counter | orders restored at startup |

---

## Configuration reference

### Risk limits

`risk_limits` rows are keyed by account plus optional symbol (NULL = account level). A symbol-specific
row wins over the account row. The seeder creates limits for `ACC-1`, `ACC-2` and the benchmark's
`BENCH` account on first start; `DEMO` is provisioned by the demo script.

| Column | Meaning |
|---|---|
| `max_order_notional` | maximum `qty × limit price` (reference price for market orders) |
| `max_position_qty` | absolute projected net position cap |
| `max_order_qty` | maximum single-order quantity |
| `fat_finger_bps` | allowed deviation from the reference price, in basis points |
| `enabled` | when false every order for the account/symbol is rejected |

Reference prices come from `orderdesk.risk.reference-prices` (default
`AAPL:100.00,MSFT:400.00,NVDA:500.00`) and are also the simulated marks for unrealized P&L.
Kill switch state is in memory and is toggled with:

```bash
curl -X POST localhost:8080/api/risk/kill-switch \
  -H 'Content-Type: application/json' \
  -d '{"scope":"GLOBAL","enabled":true,"actor":"ui:risk"}'
```

### Venues and routing

`exchange-sim/src/main/resources/venues.yml` is the simulator's source of truth:

| Field | Meaning |
|---|---|
| `id`, `port` | venue identity and FIX acceptor port |
| `basePrice`, `priceOffsetBps` | quoted price; offsets make routing decisions matter |
| `ackLatencyMs` | simulated ack latency |
| `fillProbability`, `partialFillProbability` | fill behaviour |
| `rejectRate` | random venue rejects |
| `capacity` | quantity available to the router |
| `fillDelayMs` | extra delay before fills (used to keep a working order for amend/cancel demos) |

`orderdesk.fix.venues[]` in `application.yml` mirrors the identity, port, quote offset, latency,
reject rate and capacity so the router has the same view as the simulator.

```bash
ORDERDESK_ROUTER_STRATEGY=LATENCY_WEIGHTED scripts/run-service.sh
curl localhost:8080/api/router
curl -X POST localhost:8080/api/router/strategy -H 'Content-Type: application/json' \
     -d '{"strategy":"BEST_PRICE"}'
```

### Other properties

| Property / env | Default | Meaning |
|---|---|---|
| `ORDERDESK_PORT` | `8080` | HTTP + bundled UI |
| `ORDERDESK_DB_PORT` / `ORDERDESK_DB_HOST` | `5432` / `localhost` | PostgreSQL |
| `ORDERDESK_FIX_PORT` | `9876` | client FIX acceptor |
| `orderdesk.fix.client-sessions` | `CLIENT1,CLIENT2` | allowed client CompIDs |
| `ORDERDESK_FIX_LOG_MESSAGES` | `true` | print inbound/outbound FIX to the log |
| `ORDERDESK_DATA_DIR` | `./data` | QuickFIX message store and sequence numbers |
| `orderdesk.recovery.pending-timeout-seconds` | `60` | PENDING_* age before a recovery re-query is flagged |
| `orderdesk.risk.duplicate-window-seconds` | `5` | duplicate/self-cross detection window |
| `orderdesk.risk.default-reference-price` | `100.00` | fallback mark price |

---

## RESULTS

All values below are copied from the committed `results/benchmark.json`,
`results/test-summary.txt` and `results/coverage.txt` produced by this repository.

### Tests

| Suite | Tests | Result |
|---|---:|---|
| `order-core` unit tests (state machine, fill math, risk, router, position P&L) | 81 | all pass |
| `order-service` integration tests (Testcontainers PostgreSQL + embedded exchange-sim) | 16 | all pass |
| — of which idempotency/restart recovery (`OrderIdempotencyIntegrationTest`) | 8 | all pass |
| — of which trading flow (`TradingFlowIntegrationTest`) | 8 | all pass |
| `blotter-ui` Vitest unit/component tests | 13 | all pass |
| **Total** | **110** | **0 failures, 0 skipped** |

Integration coverage includes the happy path (ack → partial fill → fill), cancel and replace,
cancel-after-fill rejection, pre-trade risk rejects (notional, position, fat finger, kill switch),
multi-venue routing with a rejecting venue and re-route to a fill, a real service restart with
duplicate FIX replay and exactly-once execution state, and the Prometheus meter set after traffic.

### Coverage (JaCoCo)

| Module | Line | Branch |
|---|---:|---:|
| `order-core` | 80.04% (393/491) | 59.61% (183/307) |
| `order-service` | 68.82% (1130/1642) | 43.46% (206/474) |
| **Total** | **71.40% (1523/2133)** | **49.81% (389/781)** |

### Order flow benchmark

Each load level was run against a freshly restarted service. "Client" latency is send → first
ExecutionReport in the benchmark client; "server" latency is the Micrometer timer measured from
inbound FIX receive to outbound ExecutionReport send.

| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | Client p50 | Client p95 | Client p99 | Client max | Achieved sent/s | Achieved acks/s |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 100 | 6,000 | 6,000 | 5,467 | 91.12% | 4 | 10.10 ms | 617.87 ms | 778.98 ms | 826.76 ms | 100.01 | 99.91 |
| 500 | 30,000 | 5,295 | 4,868 | 16.23% | 5 | 19,597 ms | 68,226 ms | 73,039 ms | 73,140 ms | 500.02 | 62.27 |
| 2,000 | 120,000 | 3,212 | 2,980 | 2.48% | 2 | 38,492 ms | 78,010 ms | 80,934 ms | 80,947 ms | 2,000.00 | 37.76 |

Server-side ack latency (`orderdesk.ack.latency`):

| Target (orders/s) | Count | p50 | p95 | p99 | Max | Mean |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 6,050 | 6.68 ms | 13.50 ms | 22.94 ms | 126.74 ms | 8.17 ms |
| 500 | 9,991 | 6.16 ms | 15.07 ms | 39.71 ms | 214.14 ms | 8.54 ms |
| 2,000 | 9,105 | 7.21 ms | 14.02 ms | 27.13 ms | 193.51 ms | 9.39 ms |

Rejects were all venue rejects (random simulated reject rate); there were no risk rejects because
the `BENCH` account has deliberately large limits and each order has a unique price.

Fill distribution by venue (full fills only, from the simulator's counters):

| Target (orders/s) | VENUE-A fills | VENUE-B fills | VENUE-B rejects |
|---:|---:|---:|---:|
| 100 | 161 | 5,389 | 170 |
| 500 | 283 | 8,870 | 309 |
| 2,000 | 268 | 8,081 | 293 |

Routing strategy comparison, 50 orders/sec for 10 seconds each after a fresh restart:

| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |
|---|---:|---:|---:|---|---:|
| `BEST_PRICE` | 500 | 462 | 92.40% | `{VENUE-A: 15, VENUE-B: 447}` | 0 |
| `LATENCY_WEIGHTED` | 500 | 498 | 99.60% | `{VENUE-A: 483, VENUE-B: 448}` | 0 |

The comparison shows the expected behavioural difference: best-price concentrates almost all flow
on the cheapest venue (B), while latency-weighted spread keeps both fast venues busy and reached a
higher fill rate in this run.

### Restart recovery

| Metric | Measured |
|---|---:|
| Process restart to `/api/health` readiness | **3,898 ms** |
| Recovery pass (`RecoveryService.recover`) | **41 ms** |
| Orders restored into the working index | **445** |
| Positions restored | **1** |

The recovery pass rebuilds the live-order index from Postgres, counts working/pending orders,
flags stale `PENDING_*` orders for venue re-query via `RECOVERY_REQUERY` audit rows, and logs a
summary. The integration suite also proves that replaying the same FIX `(session, seqNum)` and the
same `client_order_id` after a restart returns the existing order with no duplicate orders,
executions or audit rows.

### Interpretation

A single FIX session sustains roughly 100 orders/sec end to end: at 100 orders/sec the benchmark
acked and filled the whole run, with a client-observed p50 of 10.1 ms and a server processing p50
of 6.7 ms. Above that the offered rate exceeds the synchronous order-path capacity (risk queries,
several durable audit/execution writes and per-fill position updates), so the inbound queue grows.
That is visible in the 500 and 2,000 orders/sec rows: server processing latency stays around
6–7 ms p50 while client-observed latency rises into tens of seconds, and the fixed 25-second drain
window counts only part of the backlog, which also depresses the reported fill rates. The
instrumentation therefore distinguishes slow processing from queueing, exactly what the two
latency columns are for. Raising sustainable throughput would need per-session parallelism or
batched persistence, which are listed as next steps below.

---

## Known limitations / next steps

- **Simulated venues.** exchange-sim imitates fills, partial fills, rejects and latency; it is not
  a matching engine, has no order book and its price is a configured base plus offset.
- **Single-node persistence and a single FIX thread per session.** Order handling is synchronous
  per session; the benchmark demonstrates the resulting throughput ceiling. Sharding by account,
  a session worker pool or batched audit/execution writes are the natural next steps.
- **In-memory operational state.** The working-order index, child-order tracker and kill switches
  are in memory. Postgres remains the source of truth for orders, executions, positions and audit,
  and recovery rebuilds the index; kill-switch state resets on restart and would be persisted in a
  production deployment.
- **Static mark prices.** Unrealized P&L uses configured reference prices rather than a live market
  data feed.
- **No authentication or user directory.** The UI actor is a fixed identity (`ui:trader` /
  `ui:analyst`); a real deployment would bind this to an authenticated trader.
- **Single database and no outbox.** Execution and audit writes are transactional, but downstream
  consumers are in-process rather than fed by an outbox/event bus.
- **Symmetric P&L only.** There is no multi-currency, fee, financing or corporate-action handling.
- Monitoring configs are reference layouts for a local Prometheus; no alert routing is configured.

## License

MIT — see [LICENSE](LICENSE).
