# Kaspa Pulse

Every public Kaspa node on a globe. Every accepted block is a pulse.

A small, Kaspa-only take on [gods-eye-view](https://github.com/bilawalsidhu/gods-eye-view):
one dark 3D globe, one dot per public Kaspa node at its public (city-level) location,
live block and transaction counters, and block-relay waves replayed from kasnodes.com
sensor measurements.

## Run

```powershell
./gradlew bootRun
# open http://localhost:8080
```

Single Spring Boot jar, one port, no database. `./gradlew bootJar` produces
`build/libs/kaspa-pulse-0.1.0.jar`.

## How it works

- **Feed (keyless wRPC)** — `WrpcEndpoints` asks the Kaspa Public Node Network resolvers
  (`eric.kaspa.stream`, `maxim.kaspa.stream`, …) for a live public node and rewrites its
  descriptor to the wRPC **JSON** WebSocket path (`wss://<node>/kaspa/mainnet/wrpc/json`).
  `JdkWrpcConnector` opens the socket with the JDK WebSocket client and subscribes with
  `{"id":…,"method":"subscribe","params":{"BlockAdded":{}}}`. Every
  `blockAddedNotification` carries a full block, which `WrpcFeed` turns into a `Block` and
  hands to `FeedService`. `WrpcConnectionJob` ticks every 5s to reconnect if the socket
  dropped or the node is unreachable. No API key, no polling, no rate limits.
  Set `KASPA_WRPC_URL` to pin a specific `wss://…/wrpc/json` endpoint instead.
- **Events** — `SsePublisher` fans events out to browsers on `GET /api/events`:
  `status` (connecting / live / retrying), `stats` (blocks, txs, blocks/s over a 5s window of
  block timestamps), and one `block` event per block added.
- **Nodes** — `NodeCatalogService` serves the bundled `nodes-snapshot.json` immediately and
  refreshes it daily from the public kasnodes.com geography page, keeping the previous
  catalog if the fetch fails. `GET /api/nodes` returns one dot per public node plus the
  crawl's country, region, hosting-provider (ASN) and time-zone breakdowns.
- **Relay** — `RelayService` serves the bundled `relay-snapshot.json` and refreshes hourly
  from the kasnodes.com block-relay page: per-country relay spread and ten sampled block
  waves (where each was heard first, and every announcing city with its delay).
  `GET /api/relay` returns it.
- **Frontend** — plain JS + [globe.gl](https://github.com/vasturiano/globe.gl) in
  `src/main/resources/static` (`index.html`, `style.css`, built `app.bundle.js`). One dot
  per public node (hover for city and country). The block-relay panel cycles through the
  sampled waves, pulsing the city that announced each block first; country and
  hosting-provider bars sit under it.
- **Endpoints** — `GET /api/nodes`, `GET /api/relay`, `GET /api/stats`, `GET /api/events` (SSE), `GET /`.

## Data sources and trust

- **Blocks & transactions** — a public Kaspa node over wRPC (JSON), discovered through the
  Kaspa Public Node Network resolver. `blockAddedNotification` fires for every block added
  to the DAG (~10/s); `txCount` is the length of the block's `transactions` array.
- **Public nodes & locations** — the community-run
  [`kasnodes.com/network/geography`](https://kasnodes.com/network/geography) page, saved as
  a snapshot (258 nodes / 157 places / 43 countries at the time of writing) and refreshed by
  `./gradlew updateNodes`. Locations are city-level IP geolocation; nodes in the same city
  are spread slightly so each is its own dot. It is not an official source, and counts are
  approximate. An independent community map (`nodes.kaspa.ws`) reported 296 nodes / 45
  countries the same day.
- **Block relay** — kasnodes.com's hourly sensors (Nuremberg, New York, Singapore)
  listen to every public node and record where each sampled block is heard first and how
  long it takes to reach other cities. That is a measurement of public-node propagation,
  not block origin: Kaspa blocks do not say which node relayed them or where they were mined.
- Why not gRPC? Public PNN nodes only expose wRPC over 443 (`/wrpc/borsh` and
  `/wrpc/json`); kaspad's gRPC port 16110 is not reachable on them. wRPC JSON is the same
  node RPC, keyless and streaming.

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

Unit tests cover the block JSON parser, wRPC message parser (against a captured
`blockAddedNotification`), resolver endpoint discovery, feed reconnect/state logic, stats,
node page parser, expander, catalog service, feed service transitions, a MockMvc
SSE/endpoint integration test, and a metrics test that scrapes `/actuator/prometheus` and
the health probes from a running server.

## Deployment

Single container, single replica, no secrets required.

- **Quality gate (PRs)** — `.github/workflows/quality-gate.yaml` runs crapper (CRAP, with
  Gradle + JaCoCo coverage) and dryer (duplication) on the lines a PR changes, comments the
  results on the PR, and fails on CRAP ≥ 10 or similarity ≥ 0.8. No agent is involved; if
  the tools cannot run the check stays green and the reason is commented.
- **Image** — `Dockerfile` builds the boot jar and runs it on `eclipse-temurin:21-jre` as
  uid/gid 1000 with a writable `/tmp` only. Ports: `8080` (public app), `9090` (internal
  health + Prometheus).
- **CI/CD** — `.github/workflows/build-and-push.yaml` runs tests + kubeconform + the
  delivery contract check, builds and publishes the `linux/arm64` image to
  `ghcr.io/danieliyahu1/kaspa-pulse` (tags `latest` and `sha-<commit>`), smoke-tests the
  published image read-only, then commits `chore: pin image to <commit>` which rewrites
  `deploy/deployment.yaml` to `ghcr.io/danieliyahu1/kaspa-pulse:sha-<commit>@sha256:<digest>`.
  That generated pin commit only touches `deploy/**`, so it does not trigger another build.
- **Manifests** — `deploy/` holds the namespace, Deployment (probes, resource limits,
  hardened pod security context), public ClusterIP Service on 8080, internal metrics
  ClusterIP Service on 9090, `VMServiceScrape`, `NetworkPolicy`, and the Grafana dashboard
  ConfigMap (`observability` namespace, label `grafana_dashboard: "1"`). Argo CD's
  `kaspa-pulse` Application (in the `oci-k3s-starter` repo) syncs this directory.
- **Public route** — the Cloudflare Tunnel route `kaspa-pulse.danieliyahu.com` →
  `http://kaspa-pulse.kaspa-pulse.svc.cluster.local:8080` (defined in
  `oci-k3s-starter/terraform/locals.tf`).
- **Metrics** — `/actuator/prometheus` on 9090 exposes `http_server_requests_seconds_*`
  (rate, errors, latency histogram), `kaspa_pulse_blocks_total`,
  `kaspa_pulse_transactions_total`, `kaspa_pulse_blocks_per_second`,
  `kaspa_pulse_wrpc_connected`, `kaspa_pulse_wrpc_connects_total`,
  `kaspa_pulse_wrpc_connect_failures_total`, `kaspa_pulse_sse_subscribers`, and the JVM /
  process binders. Probes: `/actuator/health`, `/actuator/health/readiness`,
  `/actuator/health/liveness`.

## Credits

Inspired by [gods-eye-view](https://github.com/bilawalsidhu/gods-eye-view). Earth texture
from three-globe. Node data from kasnodes.com. Blocks from the Kaspa Public Node Network
over wRPC.
