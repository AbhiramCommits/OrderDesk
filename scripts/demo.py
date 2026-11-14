#!/usr/bin/env python3
"""Scripted end-to-end demo used by scripts/demo.sh."""
import json
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime

API = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"
ACCOUNT = "DEMO"
TAG = datetime.now().strftime("%H%M%S")


def http(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(API + path, data=data, method=method,
                                     headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return response.status, json.loads(response.read().decode() or "{}")
    except urllib.error.HTTPError as error:
        return error.code, json.loads(error.read().decode() or "{}")


def create(client_order_id, qty, price, side="BUY", account=ACCOUNT):
    status, body = http("POST", "/api/orders", {
        "clientOrderId": client_order_id,
        "account": account,
        "symbol": "AAPL",
        "side": side,
        "orderType": "LIMIT",
        "timeInForce": "DAY",
        "qty": qty,
        "limitPrice": price,
        "actor": "demo:trader",
    })
    if status != 200:
        raise SystemExit(f"order creation failed: {status} {body}")
    return body


def wait_state(order_id, states, timeout=12):
    deadline = time.time() + timeout
    last = None
    while time.time() < deadline:
        status, body = http("GET", f"/api/orders/{order_id}")
        if status == 200:
            last = body["order"]
            if last["state"] in states:
                return body
        time.sleep(0.05)
    raise SystemExit(f"order {order_id} did not reach {states}; last={last['state'] if last else 'unknown'}")


def show_order(detail, title):
    order = detail["order"]
    print(f"\n== {title}")
    print(f"   {order['clientOrderId']}  {order['side']} {order['qty']} {order['symbol']} "
          f"@ {order['limitPrice']}  state={order['state']}  cum={order['cumQty']}  "
          f"avgPx={order['avgPx']}  venue={order['venue']}")
    if order["rejectReason"]:
        print(f"   reject: {order['rejectReason']}")
    for execution in detail["executions"]:
        print(f"   exec {execution['execType']:<13} {execution['lastQty']:>10} @ {execution['lastPx']}"
              f"  venue={execution['venue']}")
    for entry in detail["audit"]:
        print(f"   audit {entry['action']:<15} {entry['fromState'] or '-':<18} -> "
              f"{entry['toState'] or '-':<18} actor={entry['actor']}")


def main():
    status, _ = http("GET", "/api/health")
    if status != 200:
        raise SystemExit("order-service is not healthy")

    print("OrderDesk demo — account DEMO, symbol AAPL\n")

    split = create(f"CO-DEMO-SPLIT-{TAG}", 500, 100.05)
    detail = wait_state(split["id"], {"FILLED", "PARTIALLY_FILLED"}, timeout=15)
    show_order(detail, "NEW + multi-venue split (waiting for fills)")
    if detail["order"]["state"] != "FILLED":
        detail = wait_state(split["id"], {"FILLED"}, timeout=15)
        show_order(detail, "multi-venue order fully filled")

    amend = create(f"CO-DEMO-AMEND-{TAG}", 160, 100.06)
    waiting = wait_state(amend["id"], {"WORKING", "PARTIALLY_FILLED"}, timeout=10)
    print(f"\n== AMEND working order {waiting['order']['clientOrderId']}")
    status, amended = http("POST", f"/api/orders/{amend['id']}/amend",
                           {"qty": 120, "limitPrice": 100.10, "actor": "demo:analyst"})
    if status != 200:
        print(f"   amend rejected: {amended.get('reason')}")
    else:
        wait_state(amend["id"], {"FILLED", "WORKING", "PARTIALLY_FILLED"}, timeout=10)
        time.sleep(0.6)
        _, latest = http("GET", f"/api/orders/{amend['id']}")
        show_order(latest, "AMEND accepted and audited")

    cancel = create(f"CO-DEMO-CANCEL-{TAG}", 150, 100.04)
    wait_state(cancel["id"], {"WORKING", "PARTIALLY_FILLED"}, timeout=10)
    status, canceled = http("POST", f"/api/orders/{cancel['id']}/cancel",
                            {"actor": "demo:trader", "reason": "demo cancel"})
    if status != 200:
        print(f"   cancel rejected: {canceled.get('reason')}")
    else:
        wait_state(cancel["id"], {"CANCELED"}, timeout=10)
        _, latest = http("GET", f"/api/orders/{cancel['id']}")
        show_order(latest, "CANCEL accepted and audited")

    reject = create(f"CO-DEMO-REJECT-{TAG}", 3000, 100.00)
    _, rejected = http("GET", f"/api/orders/{reject['id']}")
    show_order(rejected, "PRE-TRADE RISK REJECT (max order quantity)")

    http("POST", "/api/risk/kill-switch", {"scope": "GLOBAL", "enabled": True, "actor": "demo:risk"})
    try:
        blocked = create(f"CO-DEMO-KILL-{TAG}", 10, 100.05)
        _, blocked_detail = http("GET", f"/api/orders/{blocked['id']}")
        show_order(blocked_detail, "KILL SWITCH blocks new orders")
    finally:
        http("POST", "/api/risk/kill-switch", {"scope": "GLOBAL", "enabled": False, "actor": "demo:risk"})
    print("\n== Kill switch released")

    _, orders = http("GET", "/api/orders?limit=200")
    demo_orders = [o for o in orders if o["account"] == ACCOUNT]
    print("\n== Orders (account DEMO)")
    print(f"   {'clientOrderId':<28} {'symbol':<6} {'side':<5} {'qty':>7} {'cum':>7} "
          f"{'avgPx':>9} {'state':<18} venue")
    for order in demo_orders[:12]:
        print(f"   {order['clientOrderId']:<28} {order['symbol']:<6} {order['side']:<5} "
              f"{float(order['qty']):>7.0f} {float(order['cumQty']):>7.2f} "
              f"{float(order['avgPx']):>9.2f} {order['state']:<18} {order['venue'] or '-'}")

    _, positions = http("GET", "/api/positions")
    demo_positions = [p for p in positions if p["account"] == ACCOUNT]
    print("\n== Positions (account DEMO)")
    if not demo_positions:
        print("   no position rows")
    else:
        print(f"   {'symbol':<6} {'netQty':>10} {'avgPx':>9} {'realized':>10} {'mark':>9} {'unrealized':>11}")
        for position in demo_positions:
            print(f"   {position['symbol']:<6} {float(position['netQty']):>10.2f} "
                  f"{float(position['avgPx']):>9.2f} {float(position['realizedPnl']):>10.2f} "
                  f"{float(position['markPrice']):>9.2f} {float(position['unrealizedPnl']):>11.2f}")

    print("\nBlotter: " + API + "/")
    print("Metrics:  " + API + "/actuator/prometheus")


if __name__ == "__main__":
    main()
