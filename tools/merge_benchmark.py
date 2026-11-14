#!/usr/bin/env python3
"""Merge per-rate benchmark runs into results/benchmark.json and benchmark.md."""
import json
import sys
from datetime import datetime, timezone
from pathlib import Path


def total_rejects(rejects):
    return sum(rejects.values()) if rejects else 0


def latency(row):
    return row["ackLatencyMs"]


def main():
    out_dir = Path(sys.argv[1])
    raw_dir = Path(sys.argv[2])
    recovery_path = raw_dir / "recovery.json"

    runs = []
    comparisons = []
    strategy = "BEST_PRICE"
    for directory in sorted(raw_dir.glob("run-*")):
        data = json.loads((directory / "benchmark.json").read_text())
        if data.get("runs"):
            runs.append(data["runs"][0])
            strategy = data.get("strategy", strategy)
        if data.get("routingComparisons"):
            comparisons.extend(data["routingComparisons"])

    runs.sort(key=lambda row: row["targetRate"])
    recovery = json.loads(recovery_path.read_text()) if recovery_path.exists() else {}
    report = {
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "strategy": strategy,
        "recoveryMs": recovery.get("readyMs", 0),
        "recoveryOrdersRestored": recovery.get("ordersLoaded", 0),
        "recoveryPositionsRestored": recovery.get("positionsRestored", 0),
        "recoveryPassMs": recovery.get("durationMs", 0),
        "runs": runs,
        "routingComparisons": comparisons,
    }
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "benchmark.json").write_text(json.dumps(report, indent=2) + "\n")

    md = []
    md.append("# OrderDesk Benchmark\n")
    md.append(f"Generated: {report['generatedAt']}\n")
    md.append(f"Routing strategy: **{strategy}**\n")
    md.append(
        f"Restart recovery: **{report['recoveryMs']} ms** to readiness, "
        f"{report['recoveryPassMs']} ms recovery pass, "
        f"{report['recoveryOrdersRestored']} orders and "
        f"{report['recoveryPositionsRestored']} positions restored "
        "(measured by stopping the service and timing the restart)\n"
    )
    md.append("Each load level runs against a freshly restarted service, so the tables are independent.\n")
    md.append("## Order flow runs\n")
    md.append(
        "| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | p50 ms | p95 ms | p99 ms | "
        "Max ms | Achieved sent/s | Achieved acks/s |"
    )
    md.append("|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
    for run in runs:
        md.append(
            f"| {run['targetRate']} | {run['ordersSent']} | {run['acksReceived']} | {run['fills']} | "
            f"{run['fillRate']:.2f}% | {total_rejects(run['rejectsByReason'])} | "
            f"{latency(run)['p50']:.2f} | {latency(run)['p95']:.2f} | {latency(run)['p99']:.2f} | "
            f"{latency(run)['max']:.2f} | {run['achievedOrdersPerSec']:.2f} | "
            f"{run['achievedAcksPerSec']:.2f} |"
        )
    md.append("\n## Server-side ack latency (Micrometer `orderdesk.ack.latency`)\n")
    md.append("| Target (orders/s) | Count | p50 ms | p95 ms | p99 ms | Max ms | Mean ms |")
    md.append("|---:|---:|---:|---:|---:|---:|---:|")
    for run in runs:
        server = run["serverAckLatency"]
        md.append(
            f"| {run['targetRate']} | {server['count']} | {server['p50Ms']:.2f} | "
            f"{server['p95Ms']:.2f} | {server['p99Ms']:.2f} | {server['maxMs']:.2f} | "
            f"{server['meanMs']:.2f} |"
        )
    md.append("\n## Rejections by reason\n")
    for run in runs:
        rejects = ", ".join(f"{key}={value}" for key, value in run["rejectsByReason"].items())
        md.append(f"- {run['targetRate']} orders/s: {rejects or 'none'}")
    md.append("\n## Fill distribution by venue\n")
    md.append("| Target (orders/s) | Venue | Fills | Venue rejects |")
    md.append("|---:|---|---:|---:|")
    for run in runs:
        if not run["venueFills"]:
            md.append(f"| {run['targetRate']} | - | 0 | 0 |")
        for venue, fills in run["venueFills"].items():
            md.append(
                f"| {run['targetRate']} | {venue} | {fills} | "
                f"{run['venueRejects'].get(venue, 0)} |"
            )
    md.append("\n## Routing strategy comparison (50 orders/s, 10s each)\n")
    md.append("| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |")
    md.append("|---|---:|---:|---:|---|---:|")
    for comparison in comparisons:
        rate = (
            comparison["fills"] / comparison["ordersSent"] * 100
            if comparison["ordersSent"]
            else 0
        )
        md.append(
            f"| {comparison['strategy']} | {comparison['ordersSent']} | {comparison['fills']} | "
            f"{rate:.2f}% | {comparison['venueFills']} | "
            f"{total_rejects(comparison['rejectsByReason'])} |"
        )
    md.append(
        "\nAck latency is measured from the inbound FIX receive to the outbound "
        "ExecutionReport send. Each rate targets the service after a fresh restart."
    )
    (out_dir / "benchmark.md").write_text("\n".join(md) + "\n")
    print(f"wrote {out_dir / 'benchmark.json'}")
    print(f"wrote {out_dir / 'benchmark.md'}")


if __name__ == "__main__":
    main()
