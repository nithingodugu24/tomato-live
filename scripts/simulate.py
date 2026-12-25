"""Run against a fresh demo database. Requires requests."""
import argparse
import hashlib
import hmac
import json
import os
import random
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import requests

parser = argparse.ArgumentParser()
parser.add_argument("--url", default="http://localhost:8080")
parser.add_argument("--orders", type=int, default=200)
parser.add_argument("--riders", type=int, default=100)
parser.add_argument("--timeout", type=int, default=120)
args = parser.parse_args()
local = Path(".env")
env = dict(line.split("=", 1) for line in local.read_text().splitlines()
           if "=" in line and not line.startswith("#")) if local.exists() else {}
secret = os.getenv("WEBHOOK_SECRET") or env.get("WEBHOOK_SECRET")
if not secret:
    parser.error("Set WEBHOOK_SECRET for the target server")

sessions = threading.local()
near = {"lat": 17.443, "lng": 78.377}


def api(path, user=None, data=None, **headers):
    if not hasattr(sessions, "http"):
        sessions.http = requests.Session()
    if user:
        headers["Authorization"] = "Bearer " + user["token"]
    if data is not None:
        headers["Content-Type"] = "application/json"
        if not isinstance(data, bytes):
            data = json.dumps(data).encode()
    response = sessions.http.request("GET" if data is None else "POST",
                                     args.url.rstrip("/") + "/api" + path,
                                     headers=headers, data=data, timeout=15)
    if not response.ok:
        raise RuntimeError(f"{path}: {response.status_code} {response.text[:200]}")
    return response.json()


def status(order, user, value):
    return api(f"/orders/{order}/status", user, {"status": value})


def place(i):
    restaurant = actors["restaurants"][i % 10]
    customer = actors["customers"][i % len(actors["customers"])]
    order = api("/orders", customer, {
        "restaurant_id": restaurant["id"], "total": 250,
        "delivery_location": {"lat": near["lat"] + random.uniform(-.02, .02), "lng": 78.38}
    }, **{"Idempotency-Key": str(uuid.uuid4())})
    oid = order["id"]
    event = json.dumps({"id": str(uuid.uuid4()), "type": "payment.succeeded",
                        "data": {"order_id": oid, "amount": order["total"]}}).encode()
    now = int(time.time())
    signature = hmac.new(secret.encode(), str(now).encode() + b"." + event, hashlib.sha256).hexdigest()
    api("/payments/webhook", data=event, **{"X-Signature": f"t={now},v1={signature}"})
    status(oid, restaurant, "ACCEPTED")
    status(oid, restaurant, "READY")
    return oid, customer


def move(rider):
    point = positions[rider["id"]]
    point["lat"] += random.uniform(-.00025, .00025)
    point["lng"] += random.uniform(-.00025, .00025)
    api("/riders/" + rider["id"] + "/location", rider, point)


def work(rider):
    rid = rider["id"]
    path = "/riders/" + rid
    for offer in api(path + "/offers", rider)["offers"]:
        order = offer["order_id"]
        if order not in customers:
            continue
        result = api(path + "/offers/" + offer["offer_id"] + "/accept", rider, {})
        if result["rider_id"] != rid or result["id"] != order:
            raise AssertionError("Assignment mismatch")
        with lock:
            if order in assigned:
                raise AssertionError("Duplicate assignment " + order)
            assigned[order] = rid
        carrying[rid][order] = time.monotonic()
        if len(carrying[rid]) > rider["capacity"]:
            raise AssertionError("Over capacity " + rid)
        status(order, rider, "PICKED_UP")
    for order, picked in list(carrying[rid].items()):
        if time.monotonic() - picked >= 5:
            status(order, rider, "DELIVERED")
            del carrying[rid][order]
            with lock:
                delivered.add(order)


def verify(oid):
    order = api("/orders/" + oid, customers[oid])
    if order["status"] != "DELIVERED" or order["rider_id"] != assigned[oid]:
        raise AssertionError("Final order mismatch " + oid)


actors = api("/eval/actors", data={"riders": args.riders, "restaurants": 10,
                                   "customers": min(500, args.orders), "near": near, "rider_capacity": 2})
riders = actors["riders"]
positions = {r["id"]: {"lat": near["lat"] + random.uniform(-.015, .015), "lng": 78.38} for r in riders}
carrying = {r["id"]: {} for r in riders}
assigned = {}
delivered = set()
lock = threading.Lock()
start = time.monotonic()
with ThreadPoolExecutor(24) as pool:
    list(pool.map(move, riders))
    next_ping = time.monotonic() + 5
    customers = dict(pool.map(place, range(args.orders)))
    if len(customers) != args.orders:
        raise AssertionError("Duplicate order ids")
    while len(delivered) < args.orders:
        now = time.monotonic()
        if now - start > args.timeout:
            raise TimeoutError("Orders still pending. Check for other online riders on this server.")
        if now >= next_ping:
            list(pool.map(move, riders))
            next_ping = now + 5
        list(pool.map(work, riders))
        print(f"{now-start:.1f}s  assigned {len(assigned)}  delivered {len(delivered)}", flush=True)
        time.sleep(.5)
    list(pool.map(verify, customers))
print(f"Verified {len(delivered)} deliveries in {time.monotonic()-start:.1f}s. No duplicate or excess assignments.")
