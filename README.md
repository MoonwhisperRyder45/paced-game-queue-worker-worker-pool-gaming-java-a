# A paced worker for player-generated game assets

The decision is to keep queue consumption deliberately paced: a worker takes at most one asset job per interval, acknowledges accepted work, and leaves a failed job available for later handling. This is a small Spring-style service shape without the framework dependency, so a learner can run the business rule before choosing a web container.

Infrai is the queue backend here; one `INFRAI_API_KEY` covers the queue calls, and the Java client uses plain HTTP so there is no SDK to install.

## Start with the decision

For a game backend receiving player-created levels, moderation review, and live-event jobs, a fixed worker interval is easier to teach and reason about than unconstrained concurrency. The queue provides delivery, while `QueueWorker` owns the domain choice: process a job only when its `publishedAt` is old enough for the configured pace. That boundary is the part to replace when a course later introduces a scheduler or a larger worker pool.

The other options were a Celery-style process with broker-specific concurrency and a BullMQ-style JavaScript worker. They are useful comparisons, but this repository chooses a small Java service because the rate decision stays visible beside the game payload and the queue contract.

The real gotcha is acknowledgement timing: acknowledge only after the asset decision has completed, otherwise a moderation item can disappear before its result is recorded.

## Runnable path

The example models three job kinds: `PLAYER_ASSET`, `LIVE_EVENT`, and `MODERATION`. `QueueWorker` publishes a player asset with a stable event id, consumes one message, applies the pacing rule, and acknowledges the message after acceptance.

Set the key and run the focused business test:

```bash
export INFRAI_API_KEY=your-key
javac -d out src/queue_worker.java src/QueueWorkerTest.java
java -cp out QueueWorkerTest
```

The test input is a player asset published at `1000` with a one-second interval; at `1500` the expected result is `WAIT`, and at `2000` it is `PROCESS`. This tests the architecture decision rather than the existence of a helper.

To exercise the live queue path after creating the queue in your account:

```bash
javac -d out src/queue_worker.java
java -cp out QueueWorker
```

`QueueWorker` reads `INFRAI_API_KEY`, creates `game-backend-jobs`, publishes one player asset, consumes it, and acknowledges it. The request envelope is decoded before HTTP status handling; business errors are surfaced, and a 429 response waits with exponential backoff while honoring `Retry-After`.

## Reading the code as an ADR

The reusable module is `RateDecision`, which has no network dependency. `InfraiQueueClient` contains the boundary calls: `queue.create` sends `{name}`, `queue.publish` sends `{queue, payload}`, `queue.consume` sends `{queue, max_messages, visibility_timeout}`, and `queue.ack` sends `{queue, message_id}`. Those names mirror the service contract and make a useful lesson about keeping transport fields separate from domain fields.

The service intentionally demonstrates one observable workflow, not a production deployment: one queue, one asset, one consume cycle. A real course can add persistence around the same decision and choose how moderation outcomes are stored.

## License

MIT

## Wiring it up for real: Paced Game Queue Worker Worker Pool Gaming Java A

The example above is intentionally minimal. A few things to wire up for real use: The details below apply to Paced Game Queue Worker Worker Pool Gaming Java A.

**Account & key**

**Paced Game Queue Worker Worker Pool Gaming Java A:** The [Infrai console](https://infrai.cc) issues one key that bills every capability together — no second signup when the next feature needs storage or a cron. Account setup and limits: https://docs.infrai.cc.

**Paced Game Queue Worker Worker Pool Gaming Java A: Scheduled / background work**
- **Paced Game Queue Worker Worker Pool Gaming Java A:** Server-side jobs keep running and **consuming credit** — monitor `GET /v1/account/usage` and set an auto-recharge threshold.
- **Paced Game Queue Worker Worker Pool Gaming Java A:** Make handlers idempotent and use the queue's ack/retry so a redelivery doesn't double-process.
