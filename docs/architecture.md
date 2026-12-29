# MiniKV architecture

Design notes for MiniKV. The visual version of this document is the
frontend's `/architecture` route; the wire format is in
[protocol.md](protocol.md), benchmark methodology in
[benchmarks.md](benchmarks.md).

> Status: **implemented — 100% of the roadmap.** The Java 21 server in
> `server/` implements everything below; the dashboard runs on simulated
> demo data by default and on the real metrics gateway when
> `NEXT_PUBLIC_MINIKV_WS_URL` is set.

## Principle

**Log first. Apply second. Recover always.**

Every write is appended to a write-ahead log (WAL) on disk, checksummed
and fsynced, before it is applied to the in-memory store and before the
client is acknowledged. That ordering is the whole durability story:
`kill -9` loses nothing that was acknowledged.

## Components

Clients connect over TCP speaking a RESP-lite text protocol:

- `redis-cli` / `nc` — text protocol
- Java client (`client/`) — typed API, AUTH, `-MOVED` following
- `cli/minikv-cli` — one-shot command launcher

Inside the MiniKV server (Java 21, zero runtime dependencies):

| Component | Role |
| --- | --- |
| TCP listener `:6380` | Virtual thread per connection; optional TLS |
| Protocol parser | RESP-lite frames + inline commands → commands |
| Session / auth | Per-connection state; `AUTH` gate when `MINIKV_PASSWORD` is set |
| Command executor | All commands; serialized write path (see below) |
| WAL writer | Append · crc32 · fsync (the crash-safe point) |
| In-memory store | `ConcurrentHashMap`; strings, counters, hashes, lists, sets + TTL index |
| Snapshotter | Full-state v2 dumps (v1 still loads); `BGREWRITEAOF` = snapshot + drop covered segments |
| Expiry sweeper | TTL scan every 100ms, removes expired keys |
| Eviction | `MINIKV_MAXMEMORY` cap; `noeviction` / `allkeys-lru` / `allkeys-lfu` / `volatile-ttl` |
| Pub/sub | In-memory channels, per-node delivery |
| Replication | Leader streams WAL records to read-only followers (`PSYNC`) |
| Cluster slots | Static 16384-slot map, `-MOVED` redirects |
| Metrics gateway | HTTP/WebSocket `:8080`, pushes stats + events to the dashboard |
| Recovery on boot | Load snapshot → replay WAL → verify crc32 → open for traffic |

On disk (`./data`):

```
wal-000042.log        active segment
wal-000041.log        sealed segment
snapshot-000040.snap  latest checkpoint (v2; v1 loads too)
manifest.json         points at the latest snapshot + its LSN
```

The dashboard (Next.js) subscribes to the metrics gateway over WebSocket
and renders keys (with type badges), the WAL live tail, evictions, role
(master/replica), and recovery replay progress.

## Write path — `SET user:1 alice`

1. **Client sends** `SET user:1 alice`
2. **Gate** — auth (`-NOAUTH`), replica (`-READONLY`), cluster slot
   (`-MOVED`), memory cap (`-OOM` under `noeviction`)
3. **Append to WAL** — lsn 9,001 · crc32 *(crash-safe point begins)*
4. **fsync** — durable on disk *(crash-safe point ends)*
5. **Apply to store** — `map.put(user:1)`; evict if over `MINIKV_MAXMEMORY`
6. **Reply** — `+OK`; record is also broadcast to followers

Crash before step 4: the client never saw `+OK`, so nothing was promised.
Crash after step 4: the record is on disk and is replayed at boot.

## Crash recovery — after `kill -9`

Runs automatically at every boot:

1. **Boot** — empty heap
2. **Load snapshot** — latest checkpoint, state at its LSN (v2 or v1)
3. **Replay WAL** — records with LSN above the snapshot's
4. **Verify crc32** — stop at torn tail, truncate there
5. **Store rebuilt**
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
is a torn write and marks the end of the valid log. Per-op payload
conventions (including collection string-lists) are in
[protocol.md](protocol.md#wal-payload-conventions).

## Segments and snapshots

Once a snapshot covers a segment, that segment is deleted. Boot time
depends on the snapshot plus the active segment, not on the whole
history. Snapshots trigger every `MINIKV_SNAPSHOT_OPS` writes (default
10,000), on `SNAPSHOT`, or on `BGREWRITEAOF` (the compaction path: dump
current state, drop every covered WAL segment). Snapshot v2 stores all
five types with absolute expiry; v1 (string/counter) snapshots from
earlier builds still load.

## Auth and TLS

- `MINIKV_PASSWORD` turns on `AUTH` for the TCP port (constant-time
  comparison), gates `PSYNC`, and becomes the token for the gateway's
  snapshot action (`?token=`, `x-minikv-token`, or a `token` field).
  Unset = open, which is how the public demo runs — never expose an
  unauthenticated node beyond a trusted network.
- `MINIKV_TLS_KEYSTORE` + `MINIKV_TLS_PASSWORD` switch `:6380` to TLS
  (JDK `SSLServerSocket`, PKCS12/JKS keystore). The metrics gateway
  stays plain HTTP/WebSocket — put it behind a TLS-terminating proxy if
  it must leave the host.

## Eviction

With `MINIKV_MAXMEMORY` set, the store tracks approximate bytes. After a
write that pushes it over the cap, victims are evicted (WAL-logged as
`DEL`, so replay/followers converge) until it is back under:
`allkeys-lru` by last access, `allkeys-lfu` by access count,
`volatile-ttl` by soonest expiry among TTL'd keys only. `noeviction`
rejects over-cap writes with `-OOM` instead. The just-written key is
never the victim. Eviction count is in `INFO` and the gateway stats.

## Pub/sub

`SUBSCRIBE`/`UNSUBSCRIBE`/`PUBLISH` with Redis-style frames. Delivery is
in-memory and per-node: not WAL-logged, not replicated, not forwarded
across cluster nodes. A slow subscriber can back up its own connection —
there is no per-subscriber queue cap yet.

## Replication

Single leader, **async, no quorum, no automatic failover** — promote a
follower manually with `REPLICAOF NO ONE`. A follower connects, `AUTH`s
if needed, sends `PSYNC`, receives a full snapshot (`+FULLRESYNC <lsn>`
+ length-prefixed v2 bytes, with records written during the snapshot
buffered behind it), then a live stream of length-prefixed WAL records,
ACKing with `REPLCONF ACK <lsn>`. It appends each record to its own WAL
before applying, so a follower crash recovers like a leader. Followers
reject client writes with `-READONLY`. Reconnects always do a full
resync (no partial-resync backlog) — simple and correct at this scale,
wasteful on huge datasets. Framing details:
[protocol.md](protocol.md#replication-psync-framing).

## Cluster

**Static hash-slot sharding, honestly scoped:** Redis Cluster slot math
(`CRC16/XMODEM(key or {hash-tag}) mod 16384`), a fixed node→range map
from `MINIKV_CLUSTER_NODES`/`MINIKV_CLUSTER_SELF`, and `-MOVED <slot>
<host:port>` for keys this node doesn't own. There is **no gossip, no
failover, no rebalancing, no slot migration** — changing the map means
restarting nodes with the new config and moving data yourself. What it
does give you: deterministic sharding, hash-tag co-location, and clients
(the Java client included) that follow redirects. Combine with
replication per shard if you need copies; the two are independent.

## Repo layout

Standard Maven layout, package-per-layer, tests mirroring packages.
Nothing stray in the repo root.

```
minikv/
  server/                          Java 21, Maven, zero runtime deps
    pom.xml  mvnw  Dockerfile
    src/main/java/dev/arif/minikv/
      Main.java  MiniKvServer.java   entry point + orchestration/recovery
      config/Config.java             env/args, fsync + eviction policies
      net/TcpServer.java             :6380, virtual thread per connection, TLS
      proto/Parser.java  Resp.java   RESP-lite framing + replies
      core/Store.java                ConcurrentHashMap, 5 types + TTL
      core/CommandExecutor.java      serialized write path, all commands
      core/Session.java              per-connection auth + subscriptions
      core/PubSub.java               channels
      core/Stats.java                ops/fsync/eviction/connection counters
      wal/WalRecord.java             record format + crc32
      wal/WalWriter.java             append, fsync, segment rotation
      wal/WalReader.java             replay, torn-tail truncation
      wal/Payloads.java              collection payload string-lists
      wal/Manifest.java              manifest.json
      snap/Snapshotter.java          v2 snapshots (v1 loads) + crc footer
      ttl/ExpirySweeper.java         100ms TTL scan
      repl/ReplicationManager.java   PSYNC leader/follower
      cluster/ClusterSlots.java      CRC16 slot map, -MOVED
      ws/MetricsGateway.java         HTTP /health /metrics + WebSocket push
      client/MinikvCli.java          minikv-cli
      util/Log.java  Json.java
    src/main/resources/application.properties   documented defaults
    src/test/java/dev/arif/minikv/   tests mirror the packages above
  client/                          Java client library (Maven)
  dashboard/                       Next.js + TypeScript + Tailwind
    src/app/  src/components/  src/lib/   (simulated + WebSocket engines)
    Dockerfile
  cli/minikv-cli                   launcher script for the Java CLI
  docs/architecture.md  protocol.md  benchmarks.md
  docker-compose.yml  render.yaml
  .github/workflows/ci.yml         dashboard build + server + client tests
  LICENSE                          MIT
```

## Design decisions worth knowing

- **Serialized write path.** One lock orders WAL append → apply → ack, so
  LSN order is replay order and `INCR` is atomic. Reads of strings stay
  lock-free; collection reads take the lock for a consistent view. This
  trades write parallelism for exact recovery; fsync dominates anyway.
- **Zero runtime dependencies.** RESP, WAL, JSON, TLS plumbing and the
  WebSocket gateway (RFC 6455 subset) are hand-rolled on the JDK.
  JUnit 5 is the only (test-scope) dependency.
- **Snapshot under the write lock.** State copy + LSN are consistent by
  construction; the pause is bounded by state size. Covered WAL segments
  are deleted only after the manifest points at the new snapshot.
- **Evictions and expiry are log records, not side effects.** Anything
  that changes state goes through the WAL, so recovery, followers and
  the dashboard all observe the same history.
- **Honest scope over feature cosplay.** Cluster and replication exist
  and work, but without failover/gossip they are building blocks, not a
  Redis Cluster replacement — the docs say so wherever they are named.
