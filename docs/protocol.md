# MiniKV protocol spec

> Status: **implemented** by the Java 21 server in `server/`
> (`dev.arif.minikv.proto` + `dev.arif.minikv.core.CommandExecutor`).

## Transport

- Plain TCP, default port **6380** (`MINIKV_PORT` / `--port`).
- One virtual thread per connection on the server.
- RESP-lite framing: a deliberately small subset of Redis's RESP, so
  `redis-cli` and `nc` can both talk to it. Pipelining is supported.
- Limits: bulk string ≤ 16 MiB, key ≤ 4 KiB, ≤ 1024 args per command.

## Commands

| Command | Effect | Reply |
| --- | --- | --- |
| `PING [msg]` | Liveness | `+PONG` / bulk msg |
| `SET key value [EX sec \| PX ms]` | Store value (WAL-logged, fsynced before reply per policy) | `+OK` |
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

Write commands follow the write path: append to WAL → crc32 → fsync
(policy `always` by default) → apply to store → reply. With
`fsync=always`, `+OK` means "durable on disk", not just "in memory".
With `everysec`/`no` the guarantee weakens exactly like Redis's
`appendfsync` settings of the same names.

## Framing (RESP-lite)

Requests are arrays of bulk strings, RESP-style:

```
*3\r\n$3\r\nSET\r\n$6\r\nuser:1\r\n$5\r\nalice\r\n
```

Replies use the usual RESP types: simple string (`+OK`), error
(`-ERR …`), integer (`:1`), bulk string (`$5\r\nalice\r\n`),
null bulk (`$-1`), arrays (`*n`).

Inline commands (`SET user:1 alice\r\n`, quotes supported) are accepted
too, so `nc localhost 6380` works for manual testing.

## Errors

- Unknown command → `-ERR unknown command '...'`
- Wrong arity → `-ERR wrong number of arguments for '...' command`
- `INCR` on a non-integer → `-ERR value is not an integer or out of range`
- Oversized key/value/frame → `-ERR ...` / protocol error + close

## WAL payload conventions

Record framing is in [architecture.md](architecture.md). The value field
carries, per op: `SET` → 8B absolute expire-at millis (0 = none) + value
bytes; `EXPIRE` → 8B expire-at; `INCR` → 8B delta; `DEL`/`FLUSHALL` →
empty. Absolute expiry makes replay deterministic across restarts.

## Metrics gateway (dashboard)

- HTTP + WebSocket on one port, default **8080** (`MINIKV_WS_PORT`, or
  `$PORT` on Render/Heroku-style platforms).
- `GET /health` → `{"status":"ok","keys":n,"lsn":n,"recovery":"online"}`
- `GET /metrics` → full state JSON (stats, first 200 keys with TTL/type,
  WAL tail, snapshots, replay progress).
- WebSocket upgrade on any path (dashboard uses `/metrics`): server
  pushes `{"type":"state",...}` every 500ms and `{"type":"wal",...}` per
  write; client may send `{"type":"snapshot"}` to force a snapshot.
- Dashboard wiring: set `NEXT_PUBLIC_MINIKV_WS_URL=ws://localhost:8080/metrics`
  (see `dashboard/.env.example`); unset = simulated demo data, badged in UI.
  In live mode the kill button is disabled — a browser cannot SIGKILL the
  server; kill it on its host and watch replay on restart.
