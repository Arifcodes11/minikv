<div align="center">

```
███╗   ███╗██╗███╗   ██╗██╗██╗  ██╗██╗   ██╗
████╗ ████║██║████╗  ██║██║██║ ██╔╝██║   ██║
██╔████╔██║██║██╔██╗ ██║██║█████╔╝ ██║   ██║
██║╚██╔╝██║██║██║╚██╗██║██║██╔═██╗ ╚██╗ ██╔╝
██║ ╚═╝ ██║██║██║ ╚████║██║██║  ██╗ ╚████╔╝
╚═╝     ╚═╝╚═╝╚═╝  ╚═══╝╚═╝╚═╝  ╚═╝  ╚═══╝
```

### ▰ A key-value store that remembers.

**A small Redis-style key-value store with a write-ahead log at its
heart** — every write is appended to the WAL, checksummed with crc32 and
fsynced to disk *before* it is applied to memory and acknowledged. Kill
the process mid-write with `kill -9`: it restarts, replays its log, and
comes back with every acknowledged key.

<br/>

[![Live Demo](https://img.shields.io/badge/▶_LIVE_DEMO-ffb224?style=for-the-badge&logo=vercel&logoColor=black)](https://minikv.vercel.app)
[![Dashboard](https://img.shields.io/badge/▰_DASHBOARD-1a1206?style=for-the-badge)](https://minikv.vercel.app/dashboard)
[![Architecture](https://img.shields.io/badge/▦_ARCHITECTURE-1a1206?style=for-the-badge)](https://minikv.vercel.app/architecture)
[![CI](https://img.shields.io/github/actions/workflow/status/Arifcodes11/minikv/ci.yml?style=for-the-badge&label=CI&color=ffb224)](https://github.com/Arifcodes11/minikv/actions)

![Java 21](https://img.shields.io/badge/Java-21-ffb224?style=flat-square&logo=openjdk&logoColor=black)
![Virtual Threads](https://img.shields.io/badge/Virtual_Threads-1a1206?style=flat-square)
![Zero Runtime Deps](https://img.shields.io/badge/Runtime_Deps-0-ffb224?style=flat-square)
![Next.js](https://img.shields.io/badge/Next.js-1a1206?style=flat-square&logo=nextdotjs&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-ffb224?style=flat-square&logo=typescript&logoColor=black)
![WebSocket](https://img.shields.io/badge/WebSocket-1a1206?style=flat-square)

> **Status: ~70% complete · frontend live, backend built and tested.**
> The Java 21 server (WAL, fsync, snapshots, crash recovery, metrics
> gateway) is in `server/` with tests including a real `kill -9`
> subprocess recovery test, verified locally. The hosted dashboard still
> runs **simulated demo data (badged in the UI)** until the gateway is
> deployed and `NEXT_PUBLIC_MINIKV_WS_URL` points at it — nothing here
> pretends to be live that isn't.

</div>

---

## `> why_minikv`

Most toy key-value stores keep everything in a `HashMap` and lose it all
on restart. MiniKV is built around one rule — **log first, apply second**
— the same durability idea real databases use, small enough to read end
to end.

| | |
|---|---|
| ▰ **WAL-first writes** | Append → crc32 → fsync → apply → `+OK`. An acknowledged write is already on disk |
| ⟳ **Crash recovery** | Boot loads the latest snapshot, replays newer WAL records, truncates any torn tail |
| ▦ **Snapshots + segments** | Periodic full-state dumps bound recovery time; covered WAL segments are deleted |
| ⏱ **TTL built in** | `SET … EX/PX`, `EXPIRE`, `TTL` with a background sweeper; absolute expiry makes replay deterministic |
| ⚡ **Virtual threads** | One cheap Java 21 virtual thread per connection — thousands of clients, no pool to tune |
| ◐ **Zero runtime deps** | Plain TCP, hand-rolled RESP-lite, HTTP/WebSocket gateway — JDK only |
| 🛡 **Limits everywhere** | Bulk ≤ 16 MiB, key ≤ 4 KiB, ≤ 1024 args, `KEYS` capped at 1000 — explicit, enforced |

## `> see_it_crash`

```text
$ minikv-cli SET user:1 alice
+OK                              # fsynced to the WAL before this reply

$ kill -9 $(pgrep minikv)        # pull the plug, no warning
[engine] process killed          # memory gone — only the log survives

$ ./minikv --data ./data
[recovery] snapshot lsn 9,000 loaded · replaying 1 record
[recovery] 12,481 keys restored in 212ms

$ minikv-cli GET user:1
"alice"                          # every acknowledged key, back
```

Try the visual version: open the [live demo](https://minikv.vercel.app)
and scroll — the camera flies forward through the log stages
SET → append → fsync → `kill -9` → replay — then hit kill / restart on
the [dashboard](https://minikv.vercel.app/dashboard).

## `> stack`

| Layer | Tech |
|---|---|
| **Server** | Java 21 · virtual threads · plain TCP RESP-lite on `:6380` · **zero runtime dependencies** |
| **Durability** | Write-ahead log segments + manifest · crc32 per record · fsync policy `always` / `everysec` / `no` · snapshots |
| **Gateway** | Hand-rolled HTTP/WebSocket on `:8080` — `/health`, `/metrics`, live state push every 500ms |
| **Dashboard** | Next.js + TypeScript + Tailwind · simulated demo engine with WebSocket live mode · GSAP ScrollTrigger + Lenis log journey |
| **Deploy** | Frontend on Vercel Hobby (live) · `render.yaml` ready for the gateway — **$0, no card**, limits checked first |
| **Build** | Maven wrapper · npm · GitHub Actions CI (server tests + dashboard typecheck/build) |

Amber-on-deep-ink identity throughout: `#05070d` space, one signature
amber `#ffb224` — the WAL write head, the crash-safe point — blueprint
segment grids and rectangular log-segment shapes from landing to dashboard.

## `> architecture`

```mermaid
flowchart LR
    subgraph Clients["▰ Clients"]
        CLI["minikv-cli / nc / redis-cli<br/>RESP-lite · inline"]
        Dash["Next.js dashboard<br/>simulated demo · WS live mode"]
    end
    subgraph Server["▰ MiniKV server · Java 21"]
        TCP["TCP :6380<br/>virtual thread per connection"]
        Exec["Command executor<br/>serialized write path"]
        Store["In-memory store<br/>strings · counters · TTL"]
        WAL["WAL writer<br/>append · crc32 · fsync"]
        Snap["Snapshotter<br/>LSN-stamped dumps"]
        GW["Metrics gateway :8080<br/>/health · /metrics · WebSocket"]
    end
    Disk[("Disk<br/>WAL segments · snapshots<br/>manifest.json")]

    CLI --> TCP --> Exec
    Exec -->|"1 append + fsync"| WAL --> Disk
    Exec -->|"2 apply"| Store
    Exec -->|"3 +OK"| CLI
    Snap --> Disk
    Store --> Snap
    GW --> Dash
    Disk -.->|"boot: snapshot + replay"| Store
```

### How durability works

- **Log first, apply second.** A write is appended to the WAL and fsynced
  before it touches the in-memory store. Crash before the fsync and the
  client never saw `+OK`, so nothing was promised. Crash after it and the
  record is replayed at boot.
- **crc32 on every record.** A half-written last record fails its
  checksum; recovery stops there and truncates the log. Only
  unacknowledged writes are ever lost.
- **Snapshots bound recovery time.** Periodic full-state dumps record the
  LSN they cover; boot loads the latest snapshot and replays only newer
  records. Covered WAL segments are deleted, so the log never grows forever.
- **Deterministic replay.** Expiry is stored as absolute epoch millis in
  the WAL payload, so replaying tomorrow gives the same state as replaying
  today.
- **Serialized writes, concurrent reads.** One write path keeps LSN order
  total and simple; virtual threads keep connections cheap.

> **Honest semantics:** with `fsync=always` (the default) every
> acknowledged write survives `kill -9` — tested with a real subprocess.
> `everysec` / `no` trade that guarantee for speed, exactly like Redis's
> `appendfsync` settings of the same names. This is a single-node store:
> no replication, no clustering, no auth yet — see the roadmap.

Full design notes: [docs/architecture.md](docs/architecture.md) ·
protocol spec: [docs/protocol.md](docs/protocol.md) · visual version on
the frontend's [`/architecture`](https://minikv.vercel.app/architecture) route.

## `> commands`

| Command | Effect | Reply |
|---|---|---|
| `PING [msg]` | Liveness | `+PONG` / bulk msg |
| `SET key value [EX sec \| PX ms]` | Store value (WAL-logged, fsynced before reply) | `+OK` |
| `GET key` | Read key | bulk string, or `$-1` if absent/expired |
| `DEL key [key ...]` | Delete keys (each WAL-logged) | `:n` deleted |
| `INCR key` | Atomic increment (WAL-logged) | `:n` new value |
| `EXPIRE key seconds` | Set TTL (WAL-logged) | `:1` if set, `:0` if key absent |
| `TTL key` | Seconds to live | `:n`, `-1` no TTL, `-2` absent |
| `TYPE key` | Value type | `+string` / `+counter` / `+none` |
| `KEYS pattern` | Glob match (`*`, `?`), max 1000 | array of bulk strings |
| `INFO` / `STATS` | Server stats | bulk text |
| `SNAPSHOT` | Force a snapshot + covered-segment deletion | `+OK` |
| `FLUSHALL` | Delete every key (WAL-logged, replay-safe) | `+OK` |
| `COMMAND` | List commands | array |

RESP-lite framing with pipelining, plus inline commands so
`nc localhost 6380` works for manual testing. Gateway:
`GET /health`, `GET /metrics`, WebSocket state push (dashboard uses
`/metrics`); the client may send `{"type":"snapshot"}` to force a snapshot.

## `> quick_start`

Prerequisites: **JDK 21** (Maven not needed — wrapper included) and
**Node.js 20+** for the dashboard.

```bash
# server — TCP :6380, gateway :8080, data in ./data
cd server && sh ./mvnw -B package -DskipTests
java -jar target/minikv-server.jar
nc localhost 6380                 # SET user:1 alice / GET user:1
curl localhost:8080/health

# or the whole stack — server + dashboard with live data
docker compose up --build         # dashboard :3000

# frontend alone — simulated demo data
cd dashboard && npm install && npm run dev
# live data instead:
NEXT_PUBLIC_MINIKV_WS_URL=ws://localhost:8080/metrics npm run dev

# tests — unit + real kill -9 subprocess recovery
cd server && sh ./mvnw -B test
```

**Things to try**

1. `SET user:1 alice`, then `kill -9` the server and restart it —
   `GET user:1` still returns `"alice"`.
2. `SET session:x token EX 5`, watch `TTL session:x` count down, then
   restart mid-TTL — expiry survives because it is absolute in the WAL.
3. On the [dashboard](https://minikv.vercel.app/dashboard): kill /
   restart-and-replay, prefix search (`user:*`), snapshot button.
   In live mode kill is disabled — a browser cannot SIGKILL the server;
   kill it on its host and watch replay on restart.

Config is env/flags only: `MINIKV_PORT`, `MINIKV_WS_PORT` (or `$PORT`),
`MINIKV_DATA_DIR`, `MINIKV_FSYNC=always|everysec|no`,
`MINIKV_SNAPSHOT_OPS`, `MINIKV_SEGMENT_BYTES` — defaults documented in
`server/src/main/resources/application.properties`.

Benchmark (local sandbox, pipelined SET, single connection):
~2,700 ops/sec with `fsync=always`, ~3,800 ops/sec with `fsync=no`
(small values; fsync cost is disk-dependent).

<details>
<summary><b><code>> limits</code></b> — every cap explicit, enforced, honest</summary>

<br/>

| Limit | Default |
|---|---|
| Bulk string / key / args per command | ≤ 16 MiB / ≤ 4 KiB / ≤ 1024 |
| `KEYS` result cap | 1000 |
| Snapshot trigger | every 10,000 writes (`MINIKV_SNAPSHOT_OPS`, 0 = manual only) |
| WAL segment size | 16 MiB (`MINIKV_SEGMENT_BYTES`) |
| Fsync policy | `always` (durable ack) · `everysec` · `no` |
| Metrics push | state every 500ms, first 200 keys in `/metrics` |
| Connections | one virtual thread each, pipelining supported |

**Known caveats, documented not hidden:** single node — no replication or
failover; no AUTH/TLS yet, so do not expose `:6380` publicly; `KEYS` is a
full scan (fine at this scale, capped); benchmark numbers are one
connection on one disk, not a Redis shootout.

</details>

<details>
<summary><b><code>> deploy</code></b> — frontend live on $0; gateway deploy is the next step</summary>

<br/>

**Deployment principle: check platform limits before deploying — no blind
deploys.**

| Piece | Host | Trade-off accepted |
|---|---|---|
| Frontend | Vercel Hobby — **live** | 100 GB transfer/mo, personal use |
| Gateway | Render Free (`render.yaml` ready, not yet deployed) | Sleeps after idle (~1 min wake), **ephemeral disk** — WAL/snapshots do not survive redeploys, and only the HTTP/WebSocket port is public (`:6380` stays internal) |

So the hosted dashboard runs simulated demo data (badged in the UI) until
the gateway is deployed and `NEXT_PUBLIC_MINIKV_WS_URL` points at it.
Even then, Render free is a **demo gateway, not durable storage** — real
durability needs a persistent disk or your own host, where
`docker compose up --build` runs the full stack with live data.
Re-verify every free-tier number at deploy time — they change often.

</details>

## `> roadmap`

```text
[██████████████░░░░░░] ~70%
```

- **Phase 2** — deploy the gateway (Render free, limits checked) and point
  the live dashboard at real data · AUTH + TLS · `SCAN` cursor instead of
  `KEYS` · eviction policies (LRU/LFU) + max-memory cap
- **Phase 3** — replication (leader → followers over the WAL) · pub/sub ·
  hashes/lists/sets data types · AOF rewrite compaction tuning
- **Phase 4** — clustering / hash-slot sharding · published benchmark
  report vs Redis · client libraries (Java first)

## `> layout`

```text
minikv/
├── server/             Java 21 · Maven · zero runtime deps
│   ├── src/main/java/dev/arif/minikv/
│   │   ├── config/     env/flag config, documented defaults
│   │   ├── net/        TCP server, virtual thread per connection
│   │   ├── proto/      RESP-lite parser + replies
│   │   ├── core/       store, command executor, write path
│   │   ├── wal/        segments, manifest, crc32, fsync, recovery
│   │   ├── snap/       snapshots + covered-segment deletion
│   │   ├── ttl/        expiry sweeper
│   │   ├── ws/         HTTP/WebSocket metrics gateway
│   │   ├── client/     Java CLI client
│   │   └── util/       shared helpers
│   ├── src/main/resources/   documented config defaults
│   ├── src/test/java/        tests mirror the main packages
│   └── pom.xml · mvnw · Dockerfile
├── dashboard/          Next.js + TypeScript + Tailwind
│   └── src/
│       ├── app/        / · /dashboard · /architecture
│       ├── components/ landing log-journey + dashboard UI
│       └── lib/        simulated demo + WebSocket live engine
├── cli/minikv-cli      CLI launcher
├── docs/               architecture.md · protocol.md
├── .github/workflows/  CI: server tests + dashboard build
├── docker-compose.yml  server + dashboard, live data
└── render.yaml         Render Blueprint (free tier: ephemeral disk)
```

<div align="center">

▰

**Built by [Mohd Arif](https://github.com/Arifcodes11)** — Java Backend Engineer

`> a_key_value_store_that_remembers: true`

</div>
