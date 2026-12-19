# MiniKV protocol spec (draft)

> Status: **stub / draft**. The Java server is not built yet; this records
> the intended wire protocol from the design set so the frontend demo data
> and the future server agree. Expect changes during phase 1–2 of the
> build.

## Transport

- Plain TCP, default port **6380**.
- One virtual thread per connection on the server.
- RESP-lite framing: a deliberately small subset of Redis's RESP, so
  `redis-cli` and `nc` can both talk to it during development.

## Commands

| Command | Effect | Reply |
| --- | --- | --- |
| `SET key value` | Store `value` under `key` (WAL-logged, fsynced before reply) | `+OK` |
| `GET key` | Read `key` | bulk string, or `(nil)` if absent/expired |
| `DEL key` | Delete `key` (WAL-logged) | `:1` if deleted, `:0` if absent |
| `INCR key` | Increment integer counter at `key` (WAL-logged) | `:n` new value |
| `EXPIRE key seconds` | Set TTL on `key` (WAL-logged) | `:1` if set, `:0` if key absent |

Write commands (`SET`, `DEL`, `INCR`, `EXPIRE`) follow the write path:
append to WAL → crc32 → fsync → apply to store → reply. A `+OK` therefore
means "durable on disk", not just "in memory".

## Framing (RESP-lite)

Requests are arrays of bulk strings, RESP-style:

```
*3\r\n$3\r\nSET\r\n$6\r\nuser:1\r\n$5\r\nalice\r\n
```

Replies use the usual RESP types: simple string (`+OK`), error (`-ERR …`),
integer (`:1`), bulk string (`$5\r\nalice\r\n`), null bulk (`$-1`).

Inline commands (`SET user:1 alice\r\n`) are accepted too, so `nc
localhost 6380` works for manual testing.

## Errors

- Unknown command → `-ERR unknown command`
- Wrong arity → `-ERR wrong number of arguments`
- `INCR` on a non-integer value → `-ERR value is not an integer`

## Metrics gateway (dashboard)

- WebSocket on port **8080** (planned).
- Server pushes JSON events: periodic stats (ops/sec, key count, WAL
  size, snapshot LSN, connections, memory, fsync latency), WAL tail
  entries (`lsn`, `op`, `key`, crc status, fsync ms), key snapshots with
  TTLs, and recovery progress during boot replay.
- The frontend's data-layer contract for this feed already exists as the
  `MiniKVEngine` interface in `dashboard/src/lib/types.ts`; the simulated
  engine implements it today, a WebSocket client will implement it against
  this gateway later. Configure with `NEXT_PUBLIC_MINIKV_WS_URL`.
