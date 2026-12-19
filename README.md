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

**Frontend first — live at [minikv.vercel.app](https://minikv.vercel.app)**
(landing · [/dashboard](https://minikv.vercel.app/dashboard) ·
[/architecture](https://minikv.vercel.app/architecture)). This repository currently contains the complete
Next.js frontend — landing page, live dashboard, and architecture pages —
running on a **simulated demo data layer**. There is no Java server behind
it yet, and the dashboard says so in the UI ("demo data — backend not
connected"). The simulation is isolated behind a typed interface
(`dashboard/src/lib/types.ts` → `MiniKVEngine`), so wiring the real
metrics-gateway WebSocket later is a swap, not a rewrite.

Planned next, in order:

1. **Java 21 server** — virtual-thread TCP listener on `:6380`, RESP-lite
   parser, `SET` / `GET` / `DEL` / `INCR` / `EXPIRE` over a
   `ConcurrentHashMap` + TTL index.
2. **Write-ahead log + crash recovery** — append, crc32, fsync before
   `+OK`; replay on boot, torn-tail truncation.
3. **Snapshots, segments, TTL** — dump every 10k ops, rotate and delete
   covered WAL segments, expiry sweeper every 100ms.
4. **Live dashboard** — WebSocket metrics gateway on `:8080` feeding this
   frontend; kill-and-replay demo against the real server.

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
protocol draft: [docs/protocol.md](docs/protocol.md) · visual version on
the frontend's `/architecture` route.

## Repository layout

```
minikv/
  dashboard/          Next.js + TypeScript + Tailwind frontend (this is what exists today)
    src/app/          routes: / (landing) · /dashboard · /architecture
    src/components/   UI components (landing, dashboard panels)
    src/lib/          data layer: MiniKVEngine interface + simulated demo engine
  docs/               architecture notes + protocol spec draft
  docker-compose.yml  stub for the future server + dashboard stack (not runnable yet)
  server/             (planned) Java 21, Gradle — net/ proto/ core/ wal/ snap/ ttl/ ws/
  cli/                (planned) minikv-cli
```

## Run the frontend

```bash
cd dashboard
npm install
npm run dev        # http://localhost:3000
```

Production build:

```bash
npm run build
npm run start
```

The dashboard's kill / restart-and-replay buttons drive the simulated
engine: kill freezes the stats and marks keys unavailable; restart
animates snapshot load → WAL replay → open for traffic, and the keys come
back. Key search supports prefixes (`user:*`).

When the Java server exists, set `NEXT_PUBLIC_MINIKV_WS_URL` (see
`dashboard/.env.example`) to the metrics gateway, e.g.
`ws://localhost:8080/metrics`.

## Stack

- **Server (planned):** Java 21, virtual threads, plain TCP, WAL with
  crc32 + fsync, snapshots/segments, TTL sweeper.
- **Dashboard:** Next.js, TypeScript, Tailwind CSS, WebSocket.

## License

Not chosen yet.
