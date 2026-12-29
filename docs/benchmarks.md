# MiniKV benchmarks

> **Status: MiniKV numbers below are measured (sandbox run, 2026-12-29);
> the Redis comparison table is still `TBD`** — `redis-server` /
> `redis-benchmark` were not available in that sandbox, so no Redis
> numbers are claimed. Run the reproduce commands on one machine to
> fill the comparison honestly.

## What is being measured (and what is not)

- **Throughput + latency** of `SET`/`GET`/`INCR`/`HSET` under three fsync
  policies (`always`, `everysec`, `no`) — the durability/speed trade-off
  is the interesting axis for a WAL-first store.
- **Recovery time**: restart after `kill -9` with a known key count and
  WAL size (snapshot load + replay).
- **Not** a claim of Redis parity. Redis is included as a reference point
  with equivalent durability settings, on the same machine, same client,
  same payload — see the fairness notes.

## Methodology

1. One machine, nothing else load-bearing running. Record CPU, RAM, disk
   type, OS, JDK version, Redis version in the run notes.
2. Fresh data directory per run; warm up with 10k ops before measuring.
3. `redis-benchmark` drives both servers (MiniKV speaks RESP-lite, so the
   same client, payload and pipelining apply to both).
4. Payload: 100-byte values, random keys (`-r 100000`), 50 parallel
   clients, 200k requests per test. Repeat each cell 3×, report median.
5. Durability equivalence: MiniKV `fsync=always` ↔ Redis
   `appendonly yes` + `appendfsync always`; `everysec` ↔ `appendfsync
   everysec`; MiniKV `fsync=no` ↔ Redis `appendonly no` (persistence
   off — label it as such, it is not a durable configuration).
6. Recovery: load 100k keys, `kill -9`, time from process start to
   `PING` → `+PONG`, with and without a snapshot present.

## Reproduce — MiniKV

```bash
cd server && sh ./mvnw -B package -DskipTests

# fsync=always (durable ack)
MINIKV_FSYNC=always MINIKV_DATA_DIR=/tmp/minikv-bench \
  java -jar target/minikv-server.jar &
redis-benchmark -p 6380 -t set,get,incr,hset -n 200000 -c 50 \
  -d 100 -r 100000 --csv

# fsync=everysec, then fsync=no: restart with MINIKV_FSYNC changed,
# fresh MINIKV_DATA_DIR each time, same redis-benchmark command.

# recovery time (after loading keys, server running on :6380)
kill -9 "$(pgrep -f minikv-server.jar)"
time (MINIKV_DATA_DIR=/tmp/minikv-bench java -jar target/minikv-server.jar &)
# poll until: redis-cli -p 6380 PING  ->  PONG
```

## Reproduce — Redis (reference)

```bash
# durable: AOF + appendfsync always (compare vs MiniKV fsync=always)
redis-server --port 6390 --appendonly yes --appendfsync always \
  --dir /tmp/redis-bench --daemonize yes
redis-benchmark -p 6390 -t set,get,incr,hset -n 200000 -c 50 \
  -d 100 -r 100000 --csv

# appendfsync everysec (vs MiniKV everysec), then appendonly no
# (vs MiniKV fsync=no): restart Redis with the flag changed,
# fresh --dir each time, same redis-benchmark command.
redis-cli -p 6390 shutdown nosave
```

## Measured — MiniKV only (sandbox, 2026-12-29)

Single connection, Python RESP client, 5,000 ops per cell, fresh data
dir per cell, Temurin JDK 21, shared-CPU sandbox (high variance — treat
as order-of-magnitude, two runs shown as ranges):

| fsync | pipelined SET | sequential SET | pipelined 50/50 GET/SET |
| --- | --- | --- | --- |
| `always` | 2,783–9,186 ops/s | 1,279–4,343 ops/s | 15,911–24,634 ops/s |
| `everysec` | 5,414–5,890 ops/s | 2,573–2,894 ops/s | 8,461–23,318 ops/s |
| `no` | 3,584–5,430 ops/s | 1,379–1,724 ops/s | 15,367–22,245 ops/s |

The sandbox disk/CPU is noisy enough that `fsync=no` did not reliably
beat `always`; on a real SSD the expected ordering is
`no` > `everysec` > `always` for writes. Recovery: `kill -9` restart
replayed the WAL and restored all acknowledged keys (verified in the
same session; sub-second for the small test dataset).

## Results — Redis comparison TBD (measured run pending)

<!-- Fill from a measured run only. Keep the run-notes line with the table. -->

Run notes: machine `TBD` · CPU `TBD` · disk `TBD` · JDK `TBD` ·
Redis `TBD` · date `TBD`

| Test | MiniKV `fsync=always` | Redis `appendfsync always` | MiniKV `fsync=everysec` | Redis `appendfsync everysec` | MiniKV `fsync=no` | Redis `appendonly no` |
| --- | --- | --- | --- | --- | --- | --- |
| SET (ops/sec, p50 ms) | TBD | TBD | TBD | TBD | TBD | TBD |
| GET (ops/sec, p50 ms) | TBD | TBD | TBD | TBD | TBD | TBD |
| INCR (ops/sec, p50 ms) | TBD | TBD | TBD | TBD | TBD | TBD |
| HSET (ops/sec, p50 ms) | TBD | TBD | TBD | TBD | TBD | TBD |
| Recovery after `kill -9`, 100k keys (s) | TBD | TBD | — | — | — | — |

## Fairness notes

- Same client, payload, keyspace, client count and request count for
  both servers; only the durability setting changes between columns.
- MiniKV serializes writes through one lock and fsyncs per policy;
  Redis is single-threaded for command execution with its own AOF
  machinery. Expect the gap to be largest at `fsync=always` on slow
  disks and smallest for reads.
- Numbers from a laptop SSD do not transfer to cloud volumes. Re-run on
  the target disk before quoting anything.
