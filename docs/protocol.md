# MiniKV protocol spec

> Status: **implemented** by the Java 21 server in `server/`
> (`dev.arif.minikv.proto` + `dev.arif.minikv.core.CommandExecutor`).
> Design background: [architecture.md](architecture.md).

## Transport

- Plain TCP, default port **6380** (`MINIKV_PORT` / `--port`), one virtual
  thread per connection, pipelining supported.
- RESP-lite framing: a deliberately small subset of Redis's RESP, so
  `redis-cli` and `nc` can both talk to it. Inline commands
  (`SET user:1 alice\r\n`, quotes supported) are accepted too.
- Optional **TLS**: set `MINIKV_TLS_KEYSTORE` (PKCS12/JKS path) +
  `MINIKV_TLS_PASSWORD` and the TCP port serves TLS instead of plain TCP.
- Limits: bulk string ≤ 16 MiB, key ≤ 4 KiB, ≤ 1024 args per command.

Requests are arrays of bulk strings, RESP-style:

```
*3\r\n$3\r\nSET\r\n$6\r\nuser:1\r\n$5\r\nalice\r\n
```

Replies use the usual RESP types: simple string (`+OK`), error
(`-ERR …`, or a coded error below), integer (`:1`), bulk string
(`$5\r\nalice\r\n`), null bulk (`$-1`), arrays (`*n`, nestable for
`SCAN` / pub/sub frames).

## Auth

If `MINIKV_PASSWORD` is set, every command except `AUTH` is rejected with
`-NOAUTH` until the connection authenticates:

```
AUTH <password>   ->  +OK            (correct)
                  ->  -WRONGPASS …   (wrong)
```

`AUTH` with no password configured → `-ERR AUTH <password> called without
any password configured`. Comparison is constant-time. The same password
gates replication (`PSYNC` connections must `AUTH` first) and the
dashboard gateway's snapshot action (see below).

## Commands

Write commands are WAL-logged and fsynced (per `MINIKV_FSYNC`, default
`always`) before the reply: append → crc32 → fsync → apply → reply.

### Strings, counters, keys

| Command | Effect | Reply |
| --- | --- | --- |
| `PING [msg]` | Liveness | `+PONG` / bulk msg |
| `AUTH password` | Authenticate this connection | `+OK` / `-WRONGPASS` |
| `SET key value [EX sec \| PX ms]` | Store string, optional TTL (overwrites any type) | `+OK` |
| `GET key` | Read string/counter | bulk, or `$-1` if absent/expired |
| `DEL key [key ...]` | Delete keys (each WAL-logged) | `:n` deleted |
| `INCR key` | Atomic increment (creates counter at 1) | `:n` new value |
| `EXPIRE key seconds` | Set TTL | `:1` if set, `:0` if key absent |
| `TTL key` | Seconds to live | `:n`, `-1` no TTL, `-2` absent |
| `TYPE key` | Value type | `+string` / `+counter` / `+hash` / `+list` / `+set` / `+none` |
| `KEYS pattern` | Glob match (`*`, `?`), capped at 1000 | array of bulk strings |
| `SCAN cursor [MATCH pattern] [COUNT n]` | Cursor iteration over the sorted keyspace; `COUNT` 1..10000 (default 10) | `[next-cursor, [keys…]]`; cursor `0` = done |

### Hashes, lists, sets

Empty collections are deleted automatically. Wrong-type access →
`-WRONGTYPE`.

| Command | Effect | Reply |
| --- | --- | --- |
| `HSET key field value [field value ...]` | Set hash fields | `:n` new fields |
| `HGET key field` | Read one field | bulk / `$-1` |
| `HDEL key field [field ...]` | Delete fields | `:n` removed |
| `HGETALL key` | All field/value pairs | flat array |
| `HLEN key` | Field count | `:n` |
| `LPUSH key v [v ...]` / `RPUSH key v [v ...]` | Push left/right | `:n` new length |
| `LPOP key` / `RPOP key` | Pop left/right | bulk / `$-1` |
| `LRANGE key start stop` | Slice (negative indexes from the end) | array |
| `LLEN key` | List length | `:n` |
| `SADD key m [m ...]` | Add members | `:n` added |
| `SREM key m [m ...]` | Remove members | `:n` removed |
| `SMEMBERS key` | All members | array |
| `SCARD key` | Member count | `:n` |
| `SISMEMBER key member` | Membership test | `:1` / `:0` |

### Pub/sub

| Command | Effect | Reply |
| --- | --- | --- |
| `SUBSCRIBE channel [channel ...]` | Subscribe this connection | one `[subscribe, channel, count]` frame per channel |
| `UNSUBSCRIBE [channel ...]` | Unsubscribe (no args = all) | `[unsubscribe, channel, count]` frames |
| `PUBLISH channel message` | Deliver to subscribers as `[message, channel, payload]` | `:n` receivers |

Pub/sub is in-memory only (not WAL-logged) and per-node: messages are not
replicated or forwarded across cluster nodes.

### Server, replication, cluster

| Command | Effect | Reply |
| --- | --- | --- |
| `INFO` / `STATS` | Server stats (role, keys, LSN, evictions, …) | bulk text |
| `SNAPSHOT` | Force a snapshot + covered-segment deletion | `+OK` |
| `BGREWRITEAOF` | Compaction alias: snapshot now, drop covered WAL segments | `+OK` |
| `FLUSHALL` | Delete every key (WAL-logged, replay-safe) | `+OK` |
| `COMMAND` | List commands | array |
| `REPLICAOF host port` | Become a read-only follower of that leader | `+OK` |
| `REPLICAOF NO ONE` | Stop replicating, become master | `+OK` |
| `CLUSTER KEYSLOT key` | Hash slot of a key (cluster mode only) | `:slot` |
| `CLUSTER INFO` | `cluster_enabled`, state, slots, known nodes, self | bulk text |
| `CLUSTER NODES` | Static node list with slot ranges | bulk text |

## Errors

| Error | When |
| --- | --- |
| `-NOAUTH Authentication required.` | `MINIKV_PASSWORD` set and connection not authenticated |
| `-WRONGPASS invalid username-password pair or user is disabled.` | Bad `AUTH` password |
| `-WRONGTYPE Operation against a key holding the wrong kind of value` | e.g. `GET` on a hash, `HSET` on a string |
| `-MOVED <slot> <host:port>` | Cluster mode: key's slot belongs to another node |
| `-READONLY You can't write against a read only replica.` | Write command sent to a follower |
| `-OOM command not allowed when used memory > 'maxmemory'.` | `noeviction` policy and `MINIKV_MAXMEMORY` reached |
| `-ERR unknown command '...'` / `-ERR wrong number of arguments for '...' command` | Unknown command / wrong arity |
| `-ERR value is not an integer or out of range` | `INCR` on a non-integer |
| `-ERR syntax error`, `-ERR invalid cursor`, `-ERR COUNT must be 1..10000`, oversized key/value/frame | Malformed options or limits exceeded |

## Eviction

`MINIKV_MAXMEMORY` (bytes, `0` = unlimited; suffixes like `64mb` accepted)
+ `MINIKV_EVICTION`:

- `noeviction` — writes over the cap fail with `-OOM`.
- `allkeys-lru` (default) — evict least-recently-used keys.
- `allkeys-lfu` — evict least-frequently-used keys.
- `volatile-ttl` — evict keys with a TTL, soonest expiry first; keys
  without a TTL are never evicted by this policy.

Evictions are WAL-logged as `DEL` records, so replay and followers
converge on the same state. The count is exposed as `stats.evictions`
on the gateway and in `INFO`.

## WAL payload conventions

Record framing is in [architecture.md](architecture.md). Op codes:
`SET=1 DEL=2 INCR=3 EXPIRE=4 FLUSHALL=5 HSET=6 HDEL=7 LPUSH=8 RPUSH=9
LPOP=10 RPOP=11 SADD=12 SREM=13`. The value field carries, per op:

| Op | Payload |
| --- | --- |
| `SET` | 8B absolute expire-at millis (0 = none) + value bytes |
| `EXPIRE` | 8B absolute expire-at millis |
| `INCR` | 8B delta |
| `HSET` | string list: `field, value, field, value, …` |
| `HDEL` | string list: fields |
| `LPUSH` / `RPUSH` / `SADD` / `SREM` | string list: values/members |
| `DEL` / `FLUSHALL` / `LPOP` / `RPOP` | empty |

A *string list* is repeated `4B big-endian length + UTF-8 bytes`
(`wal/Payloads.java`). Absolute expiry makes replay deterministic across
restarts.

## Snapshots

Current format **v2**: magic `MKS2` | lsn 8B | count 4B | entries
(`keyLen 2B, key, type 1B, expireAt 8B, valLen 4B, value`) | crc32 4B.
Collection values are string lists (hash = `field, value, …`).
**v1** snapshots (magic `MKS1`, string/counter only) still load — the
format is versioned and backward-compatible. Snapshots are written to a
temp file, fsynced, atomically renamed; `manifest.json` is updated after.

## Replication (`PSYNC` framing)

Single leader, async, no automatic failover (promote manually with
`REPLICAOF NO ONE`). A follower (started via `MINIKV_REPLICAOF=host:port`
or the `REPLICAOF` command) connects to the leader's TCP port:

1. `AUTH <password>` first, if the leader has one.
2. Follower sends inline `PSYNC`.
3. Leader replies `+FULLRESYNC <lsn>\r\n`, then a **4B big-endian length
   + snapshot bytes** (v2 format above). Records written while the
   snapshot was taken are buffered and sent right after, so nothing is
   missed or applied twice (follower skips `lsn ≤ snapshot lsn`).
4. Leader then streams every new WAL record as **4B length + encoded
   WAL record** (same bytes as on disk, crc32 included).
5. Follower appends each record to its own WAL, applies it, and replies
   inline `REPLCONF ACK <lsn>`.

Followers reject client writes with `-READONLY`. On disconnect the
follower reconnects with backoff and re-syncs from a fresh snapshot
(full resync every time; no partial resync/backlog).

## Cluster slots

Static assignment, Redis Cluster slot math, **no gossip, no failover, no
rebalancing**:

```
slot = CRC16/XMODEM(key) mod 16384        (poly 0x1021)
```

If the key contains a non-empty `{hash-tag}`, only the tag is hashed, so
`{user:1}:profile` and `{user:1}:cart` land on the same node. Configure
every node with the same map and its own id:

```
MINIKV_CLUSTER_NODES="n1@host1:6380:0-8191,n2@host2:6380:8192-16383"
MINIKV_CLUSTER_SELF=n1
```

A key command whose slot this node doesn't own gets
`-MOVED <slot> <host:port>`; clients are expected to follow the redirect
(the Java client in `client/` does). Multi-key commands (`DEL` with
several keys) are checked on the first key — use hash-tags to co-locate.

## Metrics gateway (dashboard)

- HTTP + WebSocket on one port, default **8080** (`MINIKV_WS_PORT`, or
  `$PORT` on Render/Heroku-style platforms).
- `GET /health` → `{"status":"ok","keys":n,"lsn":n,"recovery":"online"}`
- `GET /metrics` → full state JSON: `stats` (incl. `evictions`, `role`
  = `master`/`replica`), first 200 keys (`key`, `value` — a summary like
  `"3 fields"` / `"3 items"` for collections — `ttlSeconds`, `type`),
  WAL tail, snapshots, replay progress.
- WebSocket upgrade on any path (dashboard uses `/metrics`): server
  pushes `{"type":"state",...}` every 500ms and `{"type":"wal",...}` per
  write; client may send `{"type":"snapshot"}` to force a snapshot.
- **Snapshot action auth:** when `MINIKV_PASSWORD` is set, the snapshot
  request must carry that password as a token — `?token=<password>` on
  the WebSocket URL, an `x-minikv-token` header, or
  `{"type":"snapshot","token":"<password>"}` in the message. Without a
  password configured it is open (demo mode). State pushes are read-only
  and unauthenticated — don't expose the gateway publicly with sensitive
  keys.
- Dashboard wiring: set `NEXT_PUBLIC_MINIKV_WS_URL=ws://localhost:8080/metrics`
  (see `dashboard/.env.example`); unset = simulated demo data, badged in UI.
  In live mode the kill button is disabled — a browser cannot SIGKILL the
  server; kill it on its host and watch replay on restart.
