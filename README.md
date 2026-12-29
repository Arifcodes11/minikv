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

**MiniKV** is a small Redis-style key-value store built around a
write-ahead log: every write is appended, crc32-checksummed and fsynced
*before* it is applied and acknowledged. `kill -9` it mid-write — it
restarts, replays the log, and every acknowledged key is back.

[![Live Demo](https://img.shields.io/badge/▶_LIVE_DEMO-ffb224?style=for-the-badge&logo=vercel&logoColor=black)](https://minikv.vercel.app)
[![Dashboard](https://img.shields.io/badge/▰_DASHBOARD-1a1206?style=for-the-badge)](https://minikv.vercel.app/dashboard)
[![Architecture](https://img.shields.io/badge/▦_ARCHITECTURE-1a1206?style=for-the-badge)](https://minikv.vercel.app/architecture)
[![CI](https://img.shields.io/github/actions/workflow/status/Arifcodes11/minikv/ci.yml?style=for-the-badge&label=CI&color=ffb224)](https://github.com/Arifcodes11/minikv/actions)

![Java 21](https://img.shields.io/badge/Java-21-ffb224?style=flat-square&logo=openjdk&logoColor=black)
![Virtual Threads](https://img.shields.io/badge/Virtual_Threads-1a1206?style=flat-square)
![Zero Runtime Deps](https://img.shields.io/badge/Runtime_Deps-0-ffb224?style=flat-square)
![Next.js](https://img.shields.io/badge/Next.js-1a1206?style=flat-square&logo=nextdotjs&logoColor=white)
![MIT](https://img.shields.io/badge/License-MIT-ffb224?style=flat-square)

> **Status: 100% of roadmap · live.** Server, dashboard and gateway are
> deployed; the hosted [dashboard](https://minikv.vercel.app/dashboard)
> reads real data over WebSocket (first load may wait ~1 min while the
> free service wakes).
</div>

## `> features`

- ▰ **WAL-first durability** — append → crc32 → fsync → apply → `+OK`; snapshots + segment rotation bound recovery, torn tails are truncated
- ▦ **Data types** — strings, counters, hashes, lists, sets, TTL/`EXPIRE`, `SCAN` cursor + `KEYS`
- ⚡ **Java 21, zero runtime deps** — virtual thread per connection, hand-rolled RESP-lite (`redis-cli`/`nc` friendly), pipelining
- 🔐 **AUTH + TLS** — `MINIKV_PASSWORD`, optional keystore TLS on the TCP port
- ♻ **Eviction** — `MINIKV_MAXMEMORY` with `noeviction` / `allkeys-lru` / `allkeys-lfu` / `volatile-ttl`
- 📣 **Pub/sub** — `SUBSCRIBE` / `UNSUBSCRIBE` / `PUBLISH`
- ⟳ **Replication** — `REPLICAOF` + `PSYNC` full sync, then WAL streaming to read-only followers
- ◐ **Cluster slots** — static 16384 hash slots (CRC16, `{hash-tags}`), `-MOVED` redirects
- 🧩 **Java client** in `client/`, CLI in `cli/`, live Next.js dashboard over a WebSocket metrics gateway

## `> quick_start`

```bash
docker compose up --build        # server :6380/:8080 + dashboard :3000

cd server && sh ./mvnw -B package -DskipTests
java -jar target/minikv-server.jar
nc localhost 6380                # SET user:1 alice / GET user:1
MINIKV_JAR=server/target/minikv-server.jar cli/minikv-cli SET user:1 alice
```

Config is env/flags only (`MINIKV_PORT`, `MINIKV_FSYNC=always|everysec|no`,
`MINIKV_PASSWORD`, `MINIKV_MAXMEMORY`, `MINIKV_EVICTION`, TLS, cluster,
replication) — see [docs/protocol.md](docs/protocol.md).

## `> layout`

```text
minikv/
├── server/       Java 21 · Maven · zero runtime deps · tests incl. kill -9 recovery
├── client/       Java client library
├── dashboard/    Next.js + TypeScript · simulated demo + WebSocket live mode
├── cli/          minikv-cli launcher
├── docs/         architecture.md · protocol.md · benchmarks.md
└── docker-compose.yml · render.yaml · .github/workflows/ci.yml
```

## `> honest_limits`

- Hosted demo runs on Render Free: **ephemeral disk** (WAL/snapshots don't survive redeploys) and it **sleeps after idle** — durability needs your own host or a persistent disk.
- Cluster is **static slot assignment, no failover** (no gossip, no rebalancing); replication is **async, single-leader, no automatic failover**.
- `fsync=everysec|no` trades the durable-ack guarantee for speed, exactly like Redis `appendfsync`.
- Small by design: one write lock, `KEYS` is a capped scan — read [docs/architecture.md](docs/architecture.md) before betting production on it.

Docs: [architecture](docs/architecture.md) · [protocol](docs/protocol.md) · [benchmarks](docs/benchmarks.md)

<div align="center">

▰ **Built by [Mohd Arif](https://github.com/Arifcodes11)** — Software Engineer · [MIT License](LICENSE)

`> a_key_value_store_that_remembers: true`

</div>
