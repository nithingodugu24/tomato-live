"""Local setup, ops login and mock provider. Uses only the Python standard library."""
import argparse
import base64
import hashlib
import hmac
import json
import os
from pathlib import Path
import secrets
import time
from urllib.request import Request, urlopen
from uuid import uuid4


def sign(key, data):
    return hmac.new(key.encode(), data, hashlib.sha256).digest()


def encode(data):
    return base64.urlsafe_b64encode(data).rstrip(b"=")


def token(secret):
    header = encode(b'{"alg":"HS256","typ":"JWT"}')
    payload = encode(json.dumps({"iss": "tomato", "sub": "ops", "role": "admin",
                                 "exp": int(time.time()) + 3600}).encode())
    parts = header + b"." + payload
    return (parts + b"." + encode(sign(secret, parts))).decode()


def pay(url, order_id, amount, secret):
    ts = int(time.time())
    event = {"id": str(uuid4()), "type": "payment.succeeded",
             "data": {"order_id": order_id, "amount": amount}}
    raw = json.dumps(event).encode()
    digest = sign(secret, f"{ts}.".encode() + raw).hex()
    headers = {"Content-Type": "application/json", "X-Signature": f"t={ts},v1={digest}"}
    request = Request(url.rstrip("/") + "/api/payments/webhook", data=raw, headers=headers)
    with urlopen(request, timeout=30) as response:
        print(response.read().decode())


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("init")
    commands.add_parser("admin")
    payment = commands.add_parser("pay")
    payment.add_argument("order_id")
    payment.add_argument("amount", type=float)
    payment.add_argument("--url", default="http://localhost:8080")
    args = parser.parse_args()
    path = Path(".env")
    if args.command == "init":
        if path.exists():
            parser.error(".env already exists, keeping it as is")
        with path.open("x") as out:
            out.write(f"JWT_SECRET={secrets.token_hex(48)}\nWEBHOOK_SECRET={secrets.token_hex(32)}\nENABLE_EVAL=true\n")
    else:
        config = dict(line.split("=", 1) for line in path.read_text().splitlines()
                      if "=" in line and not line.startswith("#")) if path.exists() else {}
        config.update(os.environ)
        if args.command == "admin":
            print(token(config["JWT_SECRET"]))
        else:
            pay(args.url, args.order_id, args.amount, config["WEBHOOK_SECRET"])
