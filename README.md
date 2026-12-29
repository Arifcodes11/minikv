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

**A Redis-style store with a write-ahead log at its heart** — every write
hits disk before it is acknowledged, so `kill -9` loses nothing.

[![Live Demo](https://img.shields.io/badge/▶_LIVE_DEMO-ffb224?style=for-the-badge&logo=vercel&logoColor=black)](https://minikv.vercel.app)
[![Dashboard](https://img.shields.io/badge/▰_DASHBOARD-1a1206?style=for-the-badge)](https://minikv.vercel.app/dashboard)
[![CI](https://img.shields.io/github/actions/workflow/status/Arifcodes11/minikv/ci.yml?style=for-the-badge&label=CI&color=ffb224)](https://github.com/Arifcodes11/minikv/actions)

![Java 21](https://img.shields.io/badge/Java-21-ffb224?style=flat-square&logo=openjdk&logoColor=black)
![Virtual Threads](https://img.shields.io/badge/Virtual_Threads-1a1206?style=flat-square)
![Zero Runtime Deps](https://img.shields.io/badge/Runtime_Deps-0-ffb224?style=flat-square)
![Next.js](https://img.shields.io/badge/Next.js-1a1206?style=flat-square&logo=nextdotjs&logoColor=white)

</div>

## `> see_it_crash`

```text
$ SET user:1 alice        → +OK   # WAL append → crc32 → fsync → ack
$ kill -9 <server>                # memory gone, only the log survives
$ restart → snapshot + WAL replay, every acknowledged key back
$ GET user:1              → "alice"
```

## `> why`

- ▰ **Log first, apply second** — an acknowledged write is already on disk
- ⟳ **Crash recovery** — snapshot + replay, torn tail truncated, tested with real `kill -9`
- ▦ **Snapshots + segments** — bounded recovery time, covered segments deleted
- ⏱ **TTL built in** — `EX/PX`, `EXPIRE`, absolute expiry survives restart
- ⚡ **Virtual threads** — one cheap Java 21 thread per connection
- ◐ **Zero runtime deps** — plain TCP RESP-lite + hand-rolled HTTP/WebSocket, JDK only

**Stack** — Java 21 server (`:6380` TCP, `:8080` metrics gateway) ·
Next.js dashboard · ~2,700 ops/s with `fsync=always`.

## `> quick_start`

```bash
cd server && sh ./mvnw -B package -DskipTests
java -jar target/minikv-server.jar        # nc localhost 6380 → SET/GET
docker compose up --build                 # or: server + dashboard, live data
```

Then `kill -9` it, restart, and `GET` your key back.
Visual version: [live demo](https://minikv.vercel.app) → [dashboard](https://minikv.vercel.app/dashboard).

## `> layout`

```text
server/     Java 21 — net · proto · core · wal · snap · ttl · ws · config
dashboard/  Next.js — landing · dashboard · architecture
cli/ docs/  client · architecture.md · protocol.md
```

## `> status`

`[█████████████████░░░] ~85%` — frontend + backend live, dashboard reads
real data over WebSocket (free tier sleeps, first load ~1 min; demo disk is
ephemeral). Next: AUTH/TLS, SCAN, eviction, replication. Details: [architecture](docs/architecture.md) · [protocol](docs/protocol.md)

---

<div align="center">

**Built by [Mohd Arif](https://github.com/Arifcodes11)** — Software Engineer

▰ *log first. remember everything.*

</div>
