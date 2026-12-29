# MiniKV

**A key-value store that remembers.**

MiniKV is a small Redis-style key-value store. Every write goes to a
write-ahead log (WAL) on disk — appended, checksummed with crc32, and
fsynced — *before* it is applied to memory and acknowledged. Kill the
process mid-write with `kill -9` and it restarts, replays its log, and
comes back with every acknowledged key.

```
$ minikv-cli SET user:1 alice
+OK
$ kill -9 $(pgrep minikv)
[engine] process killed
$ ./minikv --data ./data
[recovery] snapshot lsn 9,000 loaded · replaying 1 record
[recovery] 12,481 keys restored in 212ms
$ minikv-cli GET user:1
"alice"
```

## Status

**Backend + frontend built.** The Java 21 server in `server/` implements
the full design: RESP-lite TCP on `:6380` (virtual thread per connection),
WAL-first writes with crc32 + fsync, segment rotation, snapshots, TTL
sweeper, crash recovery with torn-tail truncation, and an HTTP/WebSocket
metrics gateway on `:8080` (`/health`, `/metrics`). Zero runtime
dependencies; JUnit tests include a real `kill -9` subprocess recovery
test. Frontend live at [minikv.vercel.app](https://minikv.vercel.app)
(landing · [/dashboard](https://minikv.vercel.app/dashboard) ·
[/architecture](https://minikv.vercel.app/architecture)) — the hosted
dashboard runs simulated demo data (badged in the UI) until pointed at a
running server via `NEXT_PUBLIC_MINIKV_WS_URL`.

## Run it

```bash
# Server (Java 21)
cd server && sh ./mvnw -B package -DskipTests
java -jar target/minikv-server.jar            # TCP :6380, gateway :8080, ./data
nc localhost 6380                             # SET user:1 alice / GET user:1
curl localhost:8080/health

# Or the whole stack (server + dashboard with live data)
docker compose up --build                     # dashboard :3000

# Tests + benchmark smoke
cd server && sh ./mvnw -B test
```

Config is env/flags only: `MINIKV_PORT`, `MINIKV_WS_PORT` (or `$PORT`),
`MINIKV_DATA_DIR`, `MINIKV_FSYNC=always|everysec|no`,
`MINIKV_SNAPSHOT_OPS`, `MINIKV_SEGMENT_BYTES` — see
`server/src/main/resources/application.properties`.

Benchmark (this sandbox, pipelined SET, single connection):
~2,700 ops/sec with `fsync=always`, ~3,800 ops/sec with `fsync=no` (single connection, small values; fsync cost is disk-dependent).

Durability, honestly: with `fsync=always` every acknowledged write is on
disk before `+OK`, so `kill -9` loses nothing acknowledged (tested).
`everysec`/`no` trade that guarantee for speed, like Redis. On Render's
free tier the disk is ephemeral and the service sleeps — fine for a demo
gateway, not for durable data; see `render.yaml`.

## Design

MiniKV has its own visual identity, distinct from a generic dark theme:
deep ink space (`#05070d`) with one signature amber (`#ffb224`, the WAL
write head), blueprint segment grids, starfields of tiny key-blocks, and
rectangular log-segment shapes. On the landing page, vertical scroll
flies the camera forward through the log, front view: a pinned GSAP
ScrollTrigger journey (Lenis-smoothed) brings five stages — SET → append
→ fsync → `kill -9` → replay — out of the distance toward the viewer,
each growing to full size, holding, then flying past the camera as the
next emerges, while segment gates and star layers streak radially
outward and an LSN counter ticks from 8,996 to 9,001. The dashboard and architecture pages share the same
amber-on-ink system (amber = the crash-safe point).

## How it works

- **Log first, apply second.** A write is appended to the WAL and fsynced
  before it touches the in-memory store. Crash before the fsync and the
  client never saw `+OK`, so nothing was promised. Crash after it and the
  record is replayed at boot.
- **crc32 on every record.** A half-written last record fails its
  checksum; recovery stops there and truncates the log. Only
  unacknowledged writes are ever lost.
- **Snapshots bound recovery time.** Periodic full-state dumps record the
  LSN they cover; boot loads the latest snapshot and replays only newer
  records. Covered WAL segments are deleted, so the log never grows
  forever.
- **Virtual threads.** One cheap Java 21 virtual thread per connection —
  thousands of clients without a thread pool to tune.

Full design notes: [docs/architecture.md](docs/architecture.md) ·
protocol spec: [docs/protocol.md](docs/protocol.md) · visual version on
the frontend's `/architecture` route.

## Repository layout

```
minikv/
  server/            Java 21, Maven, zero runtime deps (see docs/architecture.md)
    src/main/java/dev/arif/minikv/
      config/ net/ proto/ core/ wal/ snap/ ttl/ ws/ client/ util/
    src/main/resources/    documented config defaults
    src/test/java/         tests mirror the main packages
    pom.xml  mvnw  Dockerfile
  dashboard/         Next.js + TypeScript + Tailwind
    src/app/           routes: / · /dashboard · /architecture
    src/components/    landing + dashboard UI
    src/lib/           MiniKVEngine: simulated demo + WebSocket live engine
    Dockerfile
  cli/minikv-cli     CLI launcher (Java client in server/.../client)
  docs/              architecture.md · protocol.md
  docker-compose.yml render.yaml
  .github/workflows/ci.yml   dashboard build + server tests
```

## Run the frontend alone

```bash
cd dashboard
npm install
npm run dev        # http://localhost:3000, simulated demo data
# live data instead:
NEXT_PUBLIC_MINIKV_WS_URL=ws://localhost:8080/metrics npm run dev
```

The dashboard's kill / restart-and-replay buttons drive the simulated
engine in demo mode. In live mode kill is disabled (a browser cannot
SIGKILL the server — kill it on its host and watch replay on restart);
the snapshot button sends a real snapshot request over the WebSocket.
Key search supports prefixes (`user:*`).

## Stack

- **Server:** Java 21, virtual threads, plain TCP RESP-lite, WAL with
  crc32 + fsync, snapshots/segments, TTL sweeper, hand-rolled
  HTTP/WebSocket metrics gateway. No runtime dependencies.
- **Dashboard:** Next.js, TypeScript, Tailwind CSS, WebSocket.

## License

Not chosen yet.
