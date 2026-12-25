# Tomato Live

Spring Boot backend for assigning food orders to nearby riders and tracking a delivery over SSE.

[API docs on localhost](http://localhost:8080/docs) · [Architecture](ARCHITECTURE.md) · [Tests](src/test/java/com/nithingodugu/tomatolive) · [Deploy to Render](https://render.com/deploy?repo=https://github.com/nithingodugu24/tomato-live)

## Run locally

Use JDK 21 and Python 3.10+. Spring reads `.env` from the project root. The setup script creates random keys once. You can also copy [.env.example](.env.example) and fill in both secrets. Use at least 32 random bytes for the JWT key.

```sh
python scripts/demo.py init
./mvnw spring-boot:run
```

On Windows use `.\mvnw.cmd spring-boot:run`. Open [/docs](http://localhost:8080/docs) for Swagger UI. The OpenAPI JSON is at `/v3/api-docs`. Health check is `GET /health`.

The tested database is H2 in `./data`. PostgreSQL configuration is available but unverified. To try it, create an empty database and set `DB_URL` (JDBC URL), `DB_USER` and `DB_PASSWORD`. Spring runs [schema.sql](src/main/resources/schema.sql) at startup.

## Test logins

With `ENABLE_EVAL=true`, call `POST /api/eval/actors` without a token.

```json
{
  "riders": 2,
  "restaurants": 1,
  "customers": 1,
  "near": {"lat": 17.443, "lng": 78.377},
  "rider_capacity": 2
}
```

Use the returned IDs and tokens. Paste just the token into **Authorize** in Swagger or send `Authorization: Bearer <token>`. Switch tokens when changing roles. These JWTs last 24 hours. Each setup call creates fresh accounts. Riders start offline.

For local admin access run `python scripts/demo.py admin`. It signs a one-hour JWT with your own key. Admins can inspect orders, check delay reasons and manage statuses. The public actor endpoint cannot mint admin tokens.

## Try one delivery

1. **Customer** — `POST /api/orders` with header `Idempotency-Key: lunch-1` and the body below. Keep the returned `id`. The same customer and key return the existing order. Changing the payload with the same key gives 409.

   ```json
   {
     "restaurant_id": "<restaurant id>",
     "items": [{"name": "Veg biryani", "quantity": 2, "price": 125}],
     "total": 250,
     "delivery_location": {"lat": 17.451, "lng": 78.385}
   }
   ```

   A total alone also works with the restaurant ID. If every item has a price, the server sums the items and checks any supplied total. The drop defaults to the customer's setup location. Prices are mock inputs in one currency, with up to two decimal places.

2. **Mock provider** — `python scripts/demo.py pay <order-id> 250`. This calls `POST /api/payments/webhook`. The order stays `PLACED` with `paid=true` until the restaurant accepts it.
3. **Rider** — `POST /api/riders/{id}/location` with `{"lat":17.444,"lng":78.378}`. Repeat every five seconds. A rider goes offline after 60 seconds without a ping.
4. **Restaurant** — `POST /api/orders/{id}/status` with `{"status":"ACCEPTED"}`, then `{"status":"READY"}`. The second call queues dispatch.
5. **Rider** — poll `GET /api/riders/{id}/offers` and call `POST /api/riders/{id}/offers/{offerId}/accept` within 30 seconds. No request body is needed. Check `GET /api/riders/{id}/route` for pickup and drop stops.
6. **Assigned rider** — use the order status endpoint for `PICKED_UP`, then `DELIVERED`. Check the order with `GET /api/orders/{id}`.

The customer can cancel while `PLACED`. The restaurant or admin can cancel up to pickup. Send `{"status":"CANCELLED"}`. Delivery and cancellation are terminal. Refunds are outside this mock payment flow.

### Payment signature

The event body is `{"id":"evt-1","type":"payment.succeeded","data":{"order_id":"<id>","amount":250}}`. Set `X-Signature: t=<unix seconds>,v1=<hex>`. The hex value is HMAC-SHA256 over the timestamp, a dot and the exact request bytes, keyed with `WEBHOOK_SECRET`. The server checks a five-minute window in both directions. An invalid signature returns 401. A replay or wrong amount returns 409 and leaves the order unchanged.

### Customer tracking

Start this before marking the order ready. Use curl.exe on Windows.

```sh
curl -N -H "Authorization: Bearer <customer token>" http://localhost:8080/api/orders/<id>/track
```

Events are `snapshot`, `status`, `location` and `route`. Each includes `order_id`, `status`, `paid`, `rider_id`, `location`, `seen_at` and `eta_seconds`. Times other than the payment timestamp are Unix milliseconds. ETA is null until a rider with a fresh ping is assigned. Delivery sets it to zero. Reconnect for a fresh snapshot if disconnected. A browser client should use streaming fetch to send the bearer header.

### Support

`POST /api/support/ask` as the customer or admin.

```json
{"order_id":"<id>","question":"Why is it late?"}
```

Also try "Where is my order?". A small local naive Bayes classifier picks tracking or delay intent. The tools are `getOrder`, `snapshot` and `classifyDelay`. The response includes the calls, status, ETA and reason. Admins can query `GET /api/support/delays/{id}`. The model never supplies a status or guesses traffic conditions. No external model key is required.

Errors use one shape, for example `{"status":403,"error":"FORBIDDEN","message":"Not your order"}`.

## Tests and simulator

```sh
./mvnw verify
python -m pip install requests
python scripts/simulate.py
python scripts/simulate.py --orders 300 --riders 100
```

The default simulation creates 200 orders and 100 riders. Use a fresh instance or wait 60 seconds between runs so riders from an earlier run go offline. The script calls the real HTTP endpoints, signs payments, moves riders, accepts offers, picks up and delivers, then verifies each final order. It uses accelerated delivery times. To target a demo server pass `--url https://your-host` and supply its webhook key in the environment.

## Feature status

- Implemented JWT roles, validation, payment checks, order transitions, idempotency, queued dispatch, live tracking and support.
- One route covers multiple orders up to capacity. Search expands from 5 km to 8 km when a worker batch has at least 25 due jobs.
- Per-minute limits are 30 actor setups per IP, 60 support questions per account and 1,800 other authenticated calls per account. Excess calls return 429.
- Single application instance. Location and SSE state are local. The database stores orders, jobs and offers. No separate frontend, billing service, road routing or traffic feed.

## Deploy

```sh
docker build -t tomato-live .
docker run --rm --env-file .env -p 8080:8080 tomato-live
```

Use [render.yaml](render.yaml) for a Render blueprint. It generates the JWT key and prompts for the webhook secret. For evaluation use the exact test secret supplied in the brief and keep `ENABLE_EVAL=true`. Keep both keys out of Git. Disable the actor hook outside the demo. The service listens on `PORT` (default 8080).

Use external PostgreSQL or persistent storage for durable deployments. [Render free instances](https://render.com/docs/free) can sleep and lose local files. Check `/health`, `/docs` and an actual order flow on the public URL before submitting.

## AI usage log

OpenAI Codex assisted with the Spring Boot implementation, dispatch design, support classifier, integration tests, simulator, deployment files and documentation. The application itself uses a local intent classifier and reads order data through Java methods.
