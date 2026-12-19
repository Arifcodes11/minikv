import type {
  EngineSnapshot,
  KeyEntry,
  MiniKVEngine,
  SnapshotEntry,
  WalEntry,
  WalOp,
} from "./types";

/**
 * Simulated MiniKV engine — DEMO DATA ONLY.
 *
 * There is no Java server behind this yet. This class fabricates a
 * believable live server (ticking stats, TTL countdowns, a growing WAL
 * tail, and a kill -9 / restart-and-replay cycle) so the dashboard can be
 * designed and demoed before the backend exists.
 *
 * To go live later: implement `MiniKVEngine` over the metrics gateway
 * WebSocket (NEXT_PUBLIC_MINIKV_WS_URL, see .env.example) and swap it in
 * `createEngine()` below. The UI only depends on the interface.
 */

const INITIAL_KEYS: KeyEntry[] = [
  { key: "user:1", value: "alice", ttlSeconds: null, type: "string" },
  { key: "user:2", value: "bob", ttlSeconds: null, type: "string" },
  { key: "session:9f2", value: "eyJhbGciOiJIUzI1NiJ9…", ttlSeconds: 3541, type: "string" },
  { key: "cart:204", value: "3 items", ttlSeconds: 812, type: "string" },
  { key: "rate:ip:10.0.0.4", value: "41", ttlSeconds: 54, type: "counter" },
  { key: "lock:job:77", value: "worker-3", ttlSeconds: 12, type: "string" },
  { key: "feature:dark", value: "on", ttlSeconds: null, type: "string" },
];

const INITIAL_WAL: WalEntry[] = [
  { lsn: 8996, op: "SET", key: "cart:204", detail: "3 items", crcOk: true },
  { lsn: 8997, op: "INCR", key: "rate:ip:10.0.0.4", detail: "", crcOk: true },
  { lsn: 8998, op: "DEL", key: "session:11c", detail: "", crcOk: true },
  { lsn: 8999, op: "EXPIRE", key: "lock:job:77", detail: "15", crcOk: true },
  { lsn: 9000, op: "SET", key: "feature:dark", detail: "on", crcOk: true },
  { lsn: 9001, op: "SET", key: "user:1", detail: "alice", crcOk: true, fsyncMs: 0.4 },
];

const INITIAL_SNAPSHOTS: SnapshotEntry[] = [
  { file: "snapshot-000040.snap", lsn: 9000, sizeMb: 21.4, createdAt: "2h ago", state: "current" },
  { file: "snapshot-000039.snap", lsn: 8000, sizeMb: 20.9, createdAt: "5h ago", state: "sealed" },
  { file: "snapshot-000038.snap", lsn: 7000, sizeMb: 20.1, createdAt: "8h ago", state: "sealed" },
];

const LIVE_OPS: Array<{ op: WalOp; key: string; detail: string }> = [
  { op: "SET", key: "session:a41", detail: "eyJhbGciOi…" },
  { op: "INCR", key: "rate:ip:10.0.0.4", detail: "" },
  { op: "SET", key: "cart:207", detail: "1 item" },
  { op: "EXPIRE", key: "session:a41", detail: "3600" },
  { op: "SET", key: "user:3", detail: "carol" },
  { op: "DEL", key: "lock:job:71", detail: "" },
  { op: "INCR", key: "stats:visits", detail: "" },
  { op: "SET", key: "feature:beta", detail: "off" },
];

const REPLAY_TOTAL = 9000;
const REPLAY_DURATION_MS = 3600;

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

export class SimulatedEngine implements MiniKVEngine {
  readonly isDemo = true;

  private listeners = new Set<(snapshot: EngineSnapshot) => void>();
  private snapshot: EngineSnapshot;
  private tickTimer: ReturnType<typeof setInterval> | null = null;
  private walTimer: ReturnType<typeof setInterval> | null = null;
  private replayTimer: ReturnType<typeof setInterval> | null = null;
  private liveOpIndex = 0;
  private snapshotCounter = 40;

  constructor() {
    this.snapshot = {
      status: "online",
      stats: {
        opsPerSec: 48210,
        keyCount: 12481,
        walSizeMb: 38,
        snapshotLsn: 9000,
        currentLsn: 9001,
        uptimeSeconds: 2 * 24 * 3600 + 4 * 3600,
        connections: 128,
        memoryMb: 412,
        fsyncP50Ms: 0.4,
        opsHistory: Array.from({ length: 36 }, (_, i) =>
          Math.round(46000 + Math.sin(i / 4) * 3200 + (i % 5) * 420),
        ),
      },
      keys: INITIAL_KEYS.map((k) => ({ ...k })),
      walTail: [...INITIAL_WAL],
      snapshots: INITIAL_SNAPSHOTS.map((s) => ({ ...s })),
      replay: { progress: 53, recordsReplayed: 4812, recordsTotal: REPLAY_TOTAL, activeStep: 2 },
    };
    this.startTimers();
  }

  subscribe(listener: (snapshot: EngineSnapshot) => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  getSnapshot(): EngineSnapshot {
    return this.snapshot;
  }

  kill(): void {
    if (this.snapshot.status !== "online") return;
    this.clearReplayTimer();
    this.update({
      status: "killed",
      replay: { progress: 0, recordsReplayed: 0, recordsTotal: REPLAY_TOTAL, activeStep: -1 },
    });
  }

  restartAndReplay(): void {
    if (this.snapshot.status === "replaying") return;
    this.clearReplayTimer();
    const startedAt = Date.now();
    this.update({
      status: "replaying",
      replay: { progress: 0, recordsReplayed: 0, recordsTotal: REPLAY_TOTAL, activeStep: 0 },
    });

    this.replayTimer = setInterval(() => {
      const elapsed = Date.now() - startedAt;
      const progress = clamp(Math.round((elapsed / REPLAY_DURATION_MS) * 100), 0, 100);
      const activeStep = progress >= 100 ? 3 : progress >= 55 ? 2 : progress >= 25 ? 1 : 0;

      if (progress >= 100) {
        this.clearReplayTimer();
        const nextLsn = this.snapshot.stats.currentLsn + 1;
        this.update({
          status: "online",
          replay: {
            progress: 100,
            recordsReplayed: REPLAY_TOTAL,
            recordsTotal: REPLAY_TOTAL,
            activeStep: 3,
          },
          stats: {
            ...this.snapshot.stats,
            currentLsn: nextLsn,
            uptimeSeconds: 0,
          },
          walTail: [
            ...this.snapshot.walTail.slice(-7),
            {
              lsn: nextLsn,
              op: "SET",
              key: "user:1",
              detail: "alice",
              crcOk: true,
              fsyncMs: 0.4,
            } satisfies WalEntry,
          ],
        });
        return;
      }

      this.update({
        replay: {
          progress,
          recordsReplayed: Math.round((progress / 100) * REPLAY_TOTAL),
          recordsTotal: REPLAY_TOTAL,
          activeStep,
        },
      });
    }, 60);
  }

  takeSnapshot(): void {
    if (this.snapshot.status !== "online") return;
    this.snapshotCounter += 1;
    const lsn = this.snapshot.stats.currentLsn;
    const entry: SnapshotEntry = {
      file: `snapshot-${String(this.snapshotCounter).padStart(6, "0")}.snap`,
      lsn,
      sizeMb: Math.round((21 + Math.random() * 1.5) * 10) / 10,
      createdAt: "just now",
      state: "current",
    };
    this.update({
      snapshots: [
        entry,
        ...this.snapshot.snapshots.map((s) => ({ ...s, state: "sealed" as const })),
      ].slice(0, 6),
      stats: { ...this.snapshot.stats, snapshotLsn: lsn },
    });
  }

  dispose(): void {
    if (this.tickTimer) clearInterval(this.tickTimer);
    if (this.walTimer) clearInterval(this.walTimer);
    this.clearReplayTimer();
    this.listeners.clear();
  }

  private clearReplayTimer(): void {
    if (this.replayTimer) {
      clearInterval(this.replayTimer);
      this.replayTimer = null;
    }
  }

  private update(patch: Partial<EngineSnapshot>): void {
    this.snapshot = { ...this.snapshot, ...patch };
    for (const listener of this.listeners) listener(this.snapshot);
  }

  private startTimers(): void {
    // 1s tick: stats random-walk, TTL countdown, uptime.
    this.tickTimer = setInterval(() => {
      if (this.snapshot.status !== "online") return;
      const s = this.snapshot.stats;
      const opsPerSec = clamp(
        s.opsPerSec + Math.round((Math.random() - 0.48) * 1400),
        41000,
        56000,
      );
      this.update({
        stats: {
          ...s,
          opsPerSec,
          keyCount: clamp(s.keyCount + Math.round((Math.random() - 0.45) * 6), 12400, 12600),
          connections: clamp(s.connections + Math.round((Math.random() - 0.5) * 8), 96, 180),
          memoryMb: clamp(s.memoryMb + Math.round((Math.random() - 0.5) * 6), 380, 460),
          fsyncP50Ms: Math.round(clamp(s.fsyncP50Ms + (Math.random() - 0.5) * 0.12, 0.2, 0.9) * 10) / 10,
          uptimeSeconds: s.uptimeSeconds + 1,
          opsHistory: [...s.opsHistory.slice(-35), opsPerSec],
        },
        keys: this.snapshot.keys.map((k) => {
          if (k.ttlSeconds === null) return k;
          // Demo keys never actually expire mid-demo; the sweeper "renews"
          // the short-lived ones so the table stays populated.
          const next = k.ttlSeconds - 1;
          return { ...k, ttlSeconds: next <= 0 ? 54 : next };
        }),
      });
    }, 1000);

    // WAL tail grows while online.
    this.walTimer = setInterval(() => {
      if (this.snapshot.status !== "online") return;
      const next = LIVE_OPS[this.liveOpIndex % LIVE_OPS.length];
      this.liveOpIndex += 1;
      const lsn = this.snapshot.stats.currentLsn + 1;
      this.update({
        stats: {
          ...this.snapshot.stats,
          currentLsn: lsn,
          walSizeMb: Math.round((this.snapshot.stats.walSizeMb + 0.01) * 100) / 100,
        },
        walTail: [
          ...this.snapshot.walTail.slice(-7),
          {
            lsn,
            op: next.op,
            key: next.key,
            detail: next.detail,
            crcOk: true,
            fsyncMs: Math.round((0.3 + Math.random() * 0.3) * 10) / 10,
          } satisfies WalEntry,
        ],
      });
    }, 2600);
  }
}

/**
 * Pick the data source. Simulated demo data until the Java server exists;
 * set NEXT_PUBLIC_MINIKV_WS_URL to wire the real metrics gateway later.
 */
export function createEngine(): MiniKVEngine {
  const wsUrl = process.env.NEXT_PUBLIC_MINIKV_WS_URL;
  if (wsUrl) {
    // TODO(backend): return new WebSocketEngine(wsUrl) once the Java 21
    // metrics gateway exists. Until then, fall through to the simulation
    // rather than pretending a real backend is connected.
    console.info(
      `[minikv] NEXT_PUBLIC_MINIKV_WS_URL is set (${wsUrl}) but the WebSocket ` +
        "engine is not implemented yet — using simulated demo data.",
    );
  }
  return new SimulatedEngine();
}
