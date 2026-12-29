# MiniKV architecture

Design notes from the MiniKV design set (01 system architecture,
02 write path and recovery, 05 project plan). The visual version of this
document is the frontend's `/architecture` route.

> Status: **implemented**. The Java 21 server in `server/` implements this
> design; the dashboard runs on simulated demo data by default and on the
> real metrics gateway when `NEXT_PUBLIC_MINIKV_WS_URL` is set.

## Principle

**Log first. Apply second. Recover always.**

Every write is appended to a write-ahead log (WAL) on disk, checksummed
and fsynced, before it is applied to the in-memory store and before the
client is acknowledged. That ordering is the whole durability story:
`kill -9` loses nothing that was acknowledged.

## Components

Clients connect over TCP speaking a RESP-lite text protocol:

- `redis-cli` / `nc` — text protocol
- Java client — TCP socket

Inside the MiniKV server (Java 21):

| Component | Role |
| --- | --- |
| TCP listener `:6380` | Virtual thread per connection |
| Protocol parser | RESP-lite frames → commands |
| Command executor | `SET` `GET` `DEL` `INCR` `EXPIRE` |
| WAL writer | Append · crc32 · fsync (the crash-safe point) |
| In-memory store | `ConcurrentHashMap` + TTL index |
| Snapshotter | Dump full state every 10k ops |
| Expiry sweeper | TTL scan every 100ms, evicts expired keys |
| Metrics gateway | WebSocket `:8080`, pushes stats + events to the dashboard |
| Recovery on boot | Load snapshot → replay WAL → verify crc32 → open for traffic |

On disk (`./data`):

```
wal-000042.log        active segment
wal-000041.log        sealed segment
snapshot-000040.snap  latest checkpoint
manifest.json         points at the latest snapshot + its LSN
```

The dashboard (Next.js) subscribes to the metrics gateway over WebSocket
and renders keys, the WAL live tail, and recovery replay progress.

## Write path — `SET user:1 alice`

1. **Client sends** `SET user:1 alice`
2. **Parse** — frame to command
3. **Append to WAL** — lsn 9,001 · crc32 *(crash-safe point begins)*
4. **fsync** — durable on disk *(crash-safe point ends)*
5. **Apply to store** — `map.put(user:1)`
6. **Reply** — `+OK`

Crash before step 4: the client never saw `+OK`, so nothing was promised.
Crash after step 4: the record is on disk and is replayed at boot.

## Crash recovery — after `kill -9`

Runs automatically at every boot:

1. **Boot** — empty heap
2. **Load snapshot** — `snapshot-000040`, state at lsn 9,000
3. **Replay WAL** — records with lsn above 9,000
4. **Verify crc32** — stop at torn tail
5. **Store rebuilt** — e.g. 12,481 keys
6. **Accept traffic** — `:6380` open

A half-written last record fails its checksum. Recovery stops there and
truncates the log. Only writes that were never acknowledged are lost.

## WAL record format

One record on disk, big-endian, append only:

| Field | Size |
| --- | --- |
| magic | 1B |
| lsn | 8B |
| length | 4B |
| op | 1B |
| key len | 2B |
| key bytes | n |
| val len | 4B |
| value bytes | m |
| crc32 | 4B |

The crc32 covers everything before it. A record that fails the checksum
is a torn write and marks the end of the valid log.

## Segments and snapshots

- `wal-000041.log` — sealed, lsn 4,001 to 8,000
- `snapshot-000040.snap` — checkpoint, state at lsn 9,000
- `wal-000042.log` — active, lsn 9,001 and counting
- torn tail after a crash — truncated at last good crc

Once a snapshot covers a segment, that segment is deleted. Boot time
depends on the snapshot plus the active segment, not on the whole
history.

## Project plan

Four phases, roughly two weeks:

1. **Days 1–3 · core** — In-memory store plus TCP protocol. Virtual-thread
   TCP server, RESP-lite parser, `SET GET DEL INCR`. Test with `nc`.
   Exit: 10k ops/sec on a laptop.
2. **Days 4–7 · the hard part** — Write-ahead log and crash recovery.
   Append, crc32, fsync, replay on boot, torn-tail handling.
   Exit: `kill -9` during a write benchmark loses zero acknowledged keys.
3. **Days 8–10 · scale** — Snapshots, segments and TTL. Snapshot every
   10k ops, rotate and delete old WAL segments, `EXPIRE` with a background
   sweeper.
4. **Days 11–14 · ship** — Dashboard, demo video and landing page.
   WebSocket metrics, kill-and-replay button, README with the architecture
   images, a 60-second demo video.

The frontend (landing, dashboard, architecture pages) was built first,
ahead of this plan, against a simulated data layer with the same shape
the metrics gateway exposes. The backend then landed in one pass:
phases 1–3 (TCP protocol, WAL + recovery, snapshots/segments/TTL) plus
the metrics gateway, with JUnit tests including a real `kill -9`
subprocess recovery test. Remaining from phase 4: demo video.

## Repo layout

Standard Maven layout for the server, package-per-layer, tests mirroring
packages. Nothing stray in the repo root.

```
minikv/
  server/                          Java 21, Maven, zero runtime deps
    pom.xml  mvnw  Dockerfile
    src/main/java/dev/arif/minikv/
      Main.java  MiniKvServer.java   entry point + orchestration/recovery
      config/Config.java             env/args, fsync policy
      net/TcpServer.java             :6380, virtual thread per connection
      proto/Parser.java  Resp.java   RESP-lite framing + replies
      core/Store.java                ConcurrentHashMap + TTL index
      core/CommandExecutor.java      serialized write path, commands
      core/Stats.java                ops/fsync/connection counters
      wal/WalRecord.java             record format + crc32
      wal/WalWriter.java             append, fsync, segment rotation
      wal/WalReader.java             replay, torn-tail truncation
      wal/Manifest.java              manifest.json
      snap/Snapshotter.java          atomic snapshots + crc footer
      ttl/ExpirySweeper.java         100ms TTL scan
      ws/MetricsGateway.java         HTTP /health /metrics + WebSocket push
      client/MinikvCli.java          minikv-cli
      util/Log.java  Json.java
    src/main/resources/application.properties   documented defaults
    src/test/java/dev/arif/minikv/   tests mirror the packages above
  dashboard/                       Next.js + TypeScript + Tailwind
    src/app/  src/components/  src/lib/   (simulated + WebSocket engines)
    Dockerfile
  cli/minikv-cli                   launcher script for the Java CLI
  docs/architecture.md  protocol.md
  docker-compose.yml  render.yaml
  .github/workflows/ci.yml         dashboard build + server tests
```

Design decisions worth knowing:

- **Serialized write path.** One lock orders WAL append → apply → ack, so
  LSN order is replay order and `INCR` is atomic. Reads stay lock-free.
  This trades write parallelism for exact recovery; fsync dominates anyway.
- **Zero runtime dependencies.** RESP, WAL, JSON and the WebSocket
  gateway (RFC 6455 subset) are hand-rolled on the JDK. JUnit 5 is the
  only (test-scope) dependency.
- **Snapshot under the write lock.** State copy + LSN are consistent by
  construction; the pause is bounded by state size. Covered WAL segments
  are deleted only after the manifest points at the new snapshot.
