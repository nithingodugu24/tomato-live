# How Tomato Live works

One Spring Boot application handles a single city. The order request and the dispatch worker communicate through a database queue. There is no call to the matching logic in a controller.

```mermaid
flowchart LR
    C[Customer] -->|order or question| API[Spring MVC and JWT]
    R[Restaurant] -->|accept and mark ready| API
    P[Payment provider] -->|signed bytes| Pay[Payment controller]
    Pay --> DB[(Orders and payments)]
    API --> DB
    API -->|READY transaction| Q[(Dispatch queue)]
    Q -->|due jobs| W[Dispatch worker]
    W --> DB
    W --> O[(Offers and attempts)]
    D[Rider] -->|poll and accept| API
    API --> O
    D -->|5 second pings| L[Latest location index]
    W --> L
    L --> T[Tracking and route service]
    DB -->|after commit| T
    T -->|SSE| C
    S[Support tools] --> DB
    S --> T
    API --> S
```

## Data model

All SQL tables and indexes are defined in [schema.sql](src/main/resources/schema.sql).

| Table | What it stores | Constraint |
| --- | --- | --- |
| actors | Account role, starting coordinates, rider capacity | ID is the JWT subject |
| orders | Customer, restaurant, one nullable rider, normalized request, amount, payment flag, status, drop and timestamps | Unique customer and request key |
| payments | Event ID, amount, order and timestamp | Unique event ID and unique order ID |
| dispatch_queue | Order and next time to check it | One job per order, index on due time |
| offers | Current offer ID, rider, order and expiry | One row per order, unique offer ID |
| attempts | Last offer time for a rider and order | One row per pair |

The database is the source of truth for assignment. Rider load is the count of assigned orders in READY or PICKED_UP. Pending offers also reserve slots during matching. No counter needs to be decremented after a cancellation or delivery.

## Checkout and payment

The customer row is locked while the service looks up an idempotency key and creates the order. A retry returns the current order. The database unique constraint covers duplicate inserts too.

The webhook checks the timestamp and compares the HMAC over the raw bytes before JSON parsing. The transaction locks the order, checks the exact decimal amount and writes the event and paid flag together. The restaurant still has to accept the order.

```mermaid
stateDiagram-v2
    [*] --> PLACED
    PLACED --> ACCEPTED: restaurant after payment
    ACCEPTED --> READY: restaurant
    READY --> PICKED_UP: assigned rider
    PICKED_UP --> DELIVERED: assigned rider
    PLACED --> CANCELLED: customer or restaurant
    ACCEPTED --> CANCELLED: restaurant
    READY --> CANCELLED: restaurant
```

An admin can perform the same transitions. An offer acceptance records the rider while the order stays READY until pickup.

## Dispatch walkthrough

1. The READY transaction inserts a due job. If the transaction rolls back, neither change is visible.
2. Every 200 ms the worker takes up to 80 due IDs in time order. Each job has its own transaction. It locks the order and checks that it is still READY, unassigned and due. Duplicate worker calls become harmless after the first transaction changes the due time.
3. The worker looks up online riders, removes full riders, and chooses the nearest untried rider. Distance is measured from the restaurant. It normally searches 5 km. At 25 or more due jobs it searches 8 km. The radius change is a simple backlog heuristic.
4. It locks the chosen rider row, checks location and capacity again, inserts one offer and sets the job due at the offer deadline. With no match it retries after 1.5 seconds.
5. The accept endpoint resolves the offer, locks the order and then the rider, and recounts active orders. It consumes the offer with a conditional delete that checks the offer ID, rider and expiry. The update to the order and deletion of the job commit with it.

**Two riders race for an order.** Only one offer can exist for that order. A request for an old offer cannot consume its replacement. Concurrent accepts see the order lock in sequence. The loser gets 409.

**Two orders race for the last slot.** Both transactions need the same rider lock. The second transaction recounts after the first commits. Delivery and cancellation only reduce load. The integration suite also inserts five offers for a rider with two slots and races the five accepts.

**An accept arrives at 30 seconds.** The strict expiry check already fails, even if the worker has not run. The job removes expired offers. A rider cannot be tried again for 35 seconds from the last send. Untried riders go first, then the least recently tried rider. A single available rider can eventually get another offer.

**Restart.** Jobs and deadlines survive if the database is persistent. Assignment survives too. Pings return as riders reconnect. Open streams reconnect with a current snapshot.

## Locations, tracking and ETA

[LocationService](src/main/java/com/nithingodugu/tomatolive/service/LocationService.java) keeps the last ping per rider in a map and a sorted latitude index. Each write removes the previous point and inserts the new one in O(log n) time. Memory grows with riders, independent of the number of pings. Lookups copy a latitude band under a short lock, then run the Haversine calculation outside it. A fresh ping must be less than 60 seconds old. Cleanup only reclaims memory.

For 100 riders pinging every five seconds the average is 20 location writes per second. A dense latitude band can still contain most of the fleet. For multiple instances, move the index to Redis GEO with separate freshness timestamps, and publish committed changes and pings to a shared event stream. The current service runs as one instance.

SSE subscribers are checked against the order owner. Status events are sent after commit. Pings refresh the stream for that rider's customers. Each event includes a full snapshot. A 15-second heartbeat refreshes stale locations. The stream ends at a terminal status or after 30 minutes. There is no event history. Slow subscribers can delay synchronous delivery, so a larger gateway would use bounded per-client queues.

The rider route visits outstanding pickups first, then drops, choosing the nearest remaining stop at each step. Each leg uses straight-line distance multiplied by 1.25, 22 km/h average speed and 60 seconds per stop. The customer sees the cumulative ETA to their own drop. The other customer's address stays on the rider route. This is a greedy estimate without traffic data.

## Support and operations

The two-class model in [Intent.java](src/main/java/com/nithingodugu/tomatolive/service/Intent.java) learns word counts from short example questions at startup. It selects the response type. The tool calls read the authorized order and tracking snapshot and classify the current blocker. Only the database state selects the status sentence.

Ops can see pending payment, restaurant confirmation, rider search and offline rider flags. Time thresholds flag preparation over 20 minutes, pickup wait over 10 minutes after assignment and transit over 30 minutes. They are operational thresholds, not promised delivery times. There is no evidence for causes such as weather or traffic.

## Verification and limits

The tests use Spring MVC and H2 with parallel calls, including deliberately stale offers. The simulator uses real HTTP and the scheduled worker. A local run of the packaged JAR with 300 orders, 100 riders and two slots per rider verified every delivery in 16.8 seconds on file-backed H2. The simulation accelerates pickup and delivery. Production latency will depend on network, database and rider response time.

File-backed H2 makes the demo easy to run. PostgreSQL is an option for external storage. The worker currently recomputes occupied slots from active rows for each match. At a larger fleet size the next steps would be restricting this query to local candidates, measuring query plans, splitting the worker by zone and archiving old attempts. The evaluation hook is for synthetic accounts only.
