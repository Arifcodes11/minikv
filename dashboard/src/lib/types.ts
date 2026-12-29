/**
 * Shared types for the MiniKV dashboard data layer.
 *
 * The dashboard talks to a `MiniKVEngine`: the simulated demo engine
 * (simulated-engine.ts) by default, or the real Java metrics gateway over
 * WebSocket (ws-engine.ts) when NEXT_PUBLIC_MINIKV_WS_URL is set.
 */

export type ServerStatus = "online" | "killed" | "replaying";

export type KeyType = "string" | "counter" | "hash" | "list" | "set";

export interface KeyEntry {
  key: string;
  /** The value, or a summary for collections ("3 fields" / "3 items"). */
  value: string;
  /** Seconds until expiry, or null for no TTL. */
  ttlSeconds: number | null;
  type: KeyType;
}

export type WalOp =
  | "SET" | "DEL" | "INCR" | "EXPIRE" | "FLUSHALL"
  | "HSET" | "HDEL" | "LPUSH" | "RPUSH" | "LPOP" | "RPOP" | "SADD" | "SREM";

export interface WalEntry {
  lsn: number;
  op: WalOp;
  key: string;
  detail: string;
  crcOk: boolean;
  fsyncMs?: number;
}

export interface SnapshotEntry {
  file: string;
  lsn: number;
  sizeMb: number;
  createdAt: string;
  state: "current" | "sealed";
}

export interface ReplayState {
  /** 0-100 */
  progress: number;
  recordsReplayed: number;
  recordsTotal: number;
  /** Index of the active step in REPLAY_STEPS, -1 when idle. */
  activeStep: number;
}

export const REPLAY_STEPS = [
  "snapshot-000040 loaded",
  "wal-000041 replayed",
  "wal-000042 replaying",
  "open for traffic",
] as const;

export interface EngineStats {
  opsPerSec: number;
  keyCount: number;
  walSizeMb: number;
  snapshotLsn: number;
  currentLsn: number;
  uptimeSeconds: number;
  connections: number;
  memoryMb: number;
  fsyncP50Ms: number;
  /** Keys evicted by the maxmemory policy since boot. */
  evictions: number;
  /** Replication role reported by the gateway. */
  role: "master" | "replica";
  /** Recent ops/sec samples, oldest first, for the stats chart. */
  opsHistory: number[];
}

export interface EngineSnapshot {
  status: ServerStatus;
  stats: EngineStats;
  keys: KeyEntry[];
  walTail: WalEntry[];
  snapshots: SnapshotEntry[];
  replay: ReplayState;
}

/**
 * The contract between the dashboard UI and a MiniKV data source.
 * Implementations push a fresh immutable snapshot to subscribers on change.
 */
export interface MiniKVEngine {
  /** True when this is demo data, not a real server. Shown in the UI. */
  readonly isDemo: boolean;
  subscribe(listener: (snapshot: EngineSnapshot) => void): () => void;
  getSnapshot(): EngineSnapshot;
  kill(): void;
  restartAndReplay(): void;
  takeSnapshot(): void;
  dispose(): void;
}
