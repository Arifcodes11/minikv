/**
 * Shared types for the MiniKV dashboard data layer.
 *
 * The dashboard talks to a `MiniKVEngine`. Today the only implementation is
 * the simulated demo engine (see simulated-engine.ts). When the Java 21
 * server lands, a WebSocket implementation of this same interface will
 * connect to the metrics gateway (NEXT_PUBLIC_MINIKV_WS_URL) and the UI
 * will not need to change.
 */

export type ServerStatus = "online" | "killed" | "replaying";

export type KeyType = "string" | "counter";

export interface KeyEntry {
  key: string;
  value: string;
  /** Seconds until expiry, or null for no TTL. */
  ttlSeconds: number | null;
  type: KeyType;
}

export type WalOp = "SET" | "DEL" | "INCR" | "EXPIRE";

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
