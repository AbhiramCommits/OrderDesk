#!/usr/bin/env python3
"""Minimal FIX 4.4 client used to exercise the order gateway by hand.

It opens a FIX session to order-service, logs on, sends a NewOrderSingle,
OrderCancelRequest or OrderCancelReplaceRequest, and prints every inbound
message (acks, fills, rejects, cancel rejects) as tag=value pairs.
"""
import argparse
import socket
import sys
import time
import uuid
from datetime import datetime, timezone


def build(fields):
    body = "".join(f"{tag}={value}\x01" for tag, value in fields)
    head = f"8=FIX.4.4\x019={len(body)}\x01"
    raw = head + body
    checksum = sum(raw.encode()) % 256
    return raw + f"10={checksum:03d}\x01"


def parse(message):
    return dict(part.split("=", 1) for part in message.split("\x01") if "=" in part)


def utc_timestamp():
    return datetime.now(timezone.utc).strftime("%Y%m%d-%H:%M:%S.%f")[:-3]


class Client:
    def __init__(self, host, port):
        self.socket = socket.create_connection((host, port), timeout=10)
        self.socket.settimeout(1.0)
        self.sequence = 1
        self.buffer = b""

    def send(self, msg_type, body, sender, target):
        fields = [
            ("35", msg_type),
            ("49", sender),
            ("56", target),
            ("34", str(self.sequence)),
            ("52", utc_timestamp()),
            ("98", "0"),
            ("108", "30"),
        ]
        fields.extend(body)
        self.sequence += 1
        raw = build(fields)
        self.socket.sendall(raw.encode())
        print(f"OUT {msg_type}: {raw.replace(chr(1), '|')}")

    def read_messages(self, seconds):
        deadline = time.time() + seconds
        messages = []
        while time.time() < deadline:
            try:
                chunk = self.socket.recv(65536)
                if not chunk:
                    break
                self.buffer += chunk
            except socket.timeout:
                continue
            while True:
                start = self.buffer.find(b"8=FIX.4.4\x01")
                if start < 0:
                    self.buffer = b""
                    break
                end = self.buffer.find(b"\x0110=", start)
                if end < 0:
                    break
                end = self.buffer.find(b"\x01", end + 1)
                if end < 0:
                    break
                raw = self.buffer[start:end + 1]
                self.buffer = self.buffer[end + 1:]
                candidate = raw.decode(errors="replace")
                fields = parse(candidate)
                if "10" not in fields:
                    continue
                messages.append(fields)
                print(f"IN  {fields.get('35')}: {candidate.replace(chr(1), '|')}")
                if fields.get("35") == "8":
                    print(f"    state: execType={fields.get('150')} ordStatus={fields.get('39')} "
                          f"cum={fields.get('14')} leaves={fields.get('151')} avgPx={fields.get('6')} "
                          f"text={fields.get('58', '')}")
        return messages

    def close(self, sender, target):
        try:
            self.send("5", [], sender, target)
            self.read_messages(0.5)
        finally:
            self.socket.close()


def main():
    parser = argparse.ArgumentParser(description="Send FIX 4.4 orders to OrderDesk")
    parser.add_argument("--host", default="localhost")
    parser.add_argument("--port", type=int, default=9876)
    parser.add_argument("--sender", default="CLIENT1")
    parser.add_argument("--target", default="ORDERDESK")
    parser.add_argument("--action", choices=["new", "cancel", "replace"], default="new")
    parser.add_argument("--symbol", default="AAPL")
    parser.add_argument("--side", choices=["BUY", "SELL"], default="BUY")
    parser.add_argument("--qty", default="100")
    parser.add_argument("--price", default="100.05")
    parser.add_argument("--account", default="ACC-1")
    parser.add_argument("--client-order-id", default=None)
    parser.add_argument("--orig-client-order-id", default=None)
    parser.add_argument("--wait", type=float, default=5.0)
    args = parser.parse_args()

    client_order_id = args.client_order_id or f"CO-{uuid.uuid4().hex[:10].upper()}"

    client = Client(args.host, args.port)
    try:
        client.send("A", [("141", "Y")], args.sender, args.target)
        client.read_messages(2.0)

        fix_side = "1" if args.side == "BUY" else "2"
        if args.action == "new":
            body = [
                ("11", client_order_id),
                ("1", args.account),
                ("55", args.symbol),
                ("54", fix_side),
                ("40", "2"),
                ("59", "0"),
                ("38", args.qty),
                ("44", args.price),
                ("60", utc_timestamp()),
            ]
            client.send("D", body, args.sender, args.target)
        elif args.action == "cancel":
            orig = args.orig_client_order_id or client_order_id
            body = [
                ("11", f"CXL-{client_order_id}"),
                ("41", orig),
                ("55", args.symbol),
                ("54", fix_side),
                ("38", args.qty),
                ("60", utc_timestamp()),
            ]
            client.send("F", body, args.sender, args.target)
        else:
            orig = args.orig_client_order_id or client_order_id
            body = [
                ("11", f"RPL-{client_order_id}"),
                ("41", orig),
                ("55", args.symbol),
                ("54", fix_side),
                ("40", "2"),
                ("38", args.qty),
                ("44", args.price),
                ("60", utc_timestamp()),
            ]
            client.send("G", body, args.sender, args.target)

        messages = client.read_messages(args.wait)
        if not messages:
            print("No ExecutionReport received - is order-service running with FIX enabled?", file=sys.stderr)
            sys.exit(1)
    finally:
        client.close(args.sender, args.target)


if __name__ == "__main__":
    main()
