# Kaspa Pulse

Every public Kaspa node on a globe. Every accepted block is a pulse.

A small, Kaspa-only take on [gods-eye-view](https://github.com/bilawalsidhu/gods-eye-view):
one dark 3D globe, one dot per public Kaspa node at its public (city-level) location,
and a pulse across all nodes each time the network accepts a block.

## Run

```powershell
./gradlew bootRun
# open http://localhost:8080
```

Single Spring Boot jar, one port, no database. `./gradlew bootJar` produces
`build/libs/kaspa-pulse-0.1.0.jar`.

## How it works

- **Feed** — `FeedScheduler` calls `FeedService.pollOnce()` every `kaspa.poll-interval-ms`.
  `BlockPoller` reads the current sink and fetches `/blocks?lowHash=…` for the sink of two
  polls ago (catching parallel blocks), dedupes by hash, and publishes each new accepted
  block. `FeedStats` counts blocks/transactions and computes blocks/s over a 5s window of
  block timestamps.
- **Events** — `SsePublisher` fans events out to browsers on `GET /api/events`:
  `status`, `stats`, and one `block` event per accepted block.
- **Nodes** — `NodeCatalogService` serves the bundled `nodes-snapshot.json` immediately and
  refreshes it daily from the public kasnodes.com geography page, keeping the previous
  catalog if the fetch fails. `GET /api/nodes` returns it.
- **Frontend** — plain JS + [globe.gl](https://github.com/vasturiano/globe.gl) in
  `src/main/resources/static` (`index.html`, `style.css`, built `app.bundle.js`). Nodes are
  one `THREE.Points` shader layer: a core dot plus an expanding ring per pulse. Block events
  arrive in batches, so the page queues them and spreads pulses at the measured blocks/s.
- **Endpoints** — `GET /api/nodes`, `GET /api/stats`, `GET /api/events` (SSE), `GET /`.

## Rate limits (api.kaspa.org) — read before running

The public REST API is cost-based. Measured against the API with no token:

| Request | Cost (`x-cost`) |
| --- | --- |
| `GET /info/blockdag` | 1 |
| `GET /blocks?includeBlocks=true` | 10 + about 2 per returned block |
| `GET /blocks?includeBlocks=true&includeTransactions=true` | 10 + about 8 per returned block |

Responses report `ratelimit-limit: 1500`; when exceeded the API answers `429` with a
`Retry-After`. Without a token the bucket refills at only a few tokens per minute, and one
poll that returns ~250 blocks (25s of network time) costs roughly 500. So the block feed
cannot run sustained on the free bucket.

To run the live feed, provide an API token:

1. Get a data token at <https://hub.kaspa.stream> (sent as `Authorization: Bearer …`).
2. Set `KASPA_API_KEY` (or `kaspa.api-key`).
3. Lower `kaspa.poll-interval-ms` (e.g. `2500`).

Without a token the app still starts: `GET /api/nodes` works, the globe renders, and the
feed retries on each poll tick while the HUD shows `RECONNECTING`. If you see 429s, raise
`kaspa.poll-interval-ms` or add a token.

## Data sources and trust

- **Blocks & transactions** — [`api.kaspa.org`](https://api.kaspa.org). A block's
  transaction count is the length of `verboseData.transactionIds`.
- **Public nodes & locations** — the community-run
  [`kasnodes.com/network/geography`](https://kasnodes.com/network/geography) page, saved as
  a snapshot (258 nodes / 157 places / 43 countries at the time of writing) and refreshed by
  `./gradlew updateNodes`. Locations are city-level IP geolocation; nodes in the same city
  are spread slightly so each is its own dot. It is not an official source, and counts are
  approximate. An independent community map (`nodes.kaspa.ws`) reported 296 nodes / 45
  countries the same day.
- Kaspa blocks do not identify which node accepted them, so every block pulses **all** nodes.

## Frontend build

The bundle is committed. To change the UI:

```powershell
cd frontend
npm install
npm run build   # writes ../src/main/resources/static/app.bundle.js
```

## Tests

```powershell
./gradlew test
```

Unit tests cover the block JSON parser, poller (lag, dedupe, reset, pruning), stats, node
page parser, expander, catalog service, HTTP client (auth header), feed service
transitions, and a MockMvc SSE/endpoint integration test.

## Credits

Inspired by [gods-eye-view](https://github.com/bilawalsidhu/gods-eye-view). Earth texture
from three-globe. Node data from kasnodes.com. Blocks from api.kaspa.org.
