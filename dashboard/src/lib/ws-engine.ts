import type { EngineSnapshot, MiniKVEngine, WalEntry, WalOp } from "./types";

/**
 * Real MiniKV engine over the Java metrics gateway WebSocket.
 * Used only when NEXT_PUBLIC_MINIKV_WS_URL is set (see .env.example);
 * otherwise the dashboard runs the simulated demo engine and says so.
 *
 * Server pushes: {"type":"state", ...full snapshot...} every 500ms and
 * {"type":"wal", ...} per write. We accept {"type":"snapshot"} requests.
 * Kill/restart are NOT faked here: a browser cannot SIGKILL the server,
 * so those controls are disabled in real mode (see dashboard-app.tsx).
 */
const EMPTY: EngineSnapshot = {
  status: "replaying",
  stats: { opsPerSec: 0, keyCount: 0, walSizeMb: 0, snapshotLsn: 0, currentLsn: 0,
    uptimeSeconds: 0, connections: 0, memoryMb: 0, fsyncP50Ms: 0,
    evictions: 0, role: "master", opsHistory: [] },
  keys: [], walTail: [], snapshots: [],
  replay: { progress: 0, recordsReplayed: 0, recordsTotal: 0, activeStep: 0 },
};

export class WebSocketEngine implements MiniKVEngine {
  readonly isDemo = false;
  private listeners = new Set<(s: EngineSnapshot) => void>();
  private snapshot: EngineSnapshot = EMPTY;
  private ws: WebSocket | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private backoffMs = 1000;
  private disposed = false;

  constructor(private url: string) { this.connect(); }

  private connect() {
    if (this.disposed) return;
    try { this.ws = new WebSocket(this.url); }
    catch { this.scheduleReconnect(); return; }
    this.ws.onopen = () => { this.backoffMs = 1000; };
    this.ws.onmessage = (ev) => {
      try {
        const msg = JSON.parse(String(ev.data));
        if (msg.type === "state") {
          this.snapshot = { ...EMPTY, ...msg,
            stats: { ...EMPTY.stats, ...msg.stats },
            walTail: msg.walTail ?? this.snapshot.walTail };
          this.emit();
        } else if (msg.type === "wal") {
          const entry: WalEntry = { lsn: msg.lsn, op: msg.op as WalOp, key: msg.key,
            detail: msg.detail ?? "", crcOk: msg.crcOk !== false, fsyncMs: msg.fsyncMs };
          this.snapshot = { ...this.snapshot,
            walTail: [...this.snapshot.walTail.slice(-49), entry] };
          this.emit();
        }
      } catch { /* ignore malformed frames */ }
    };
    this.ws.onclose = () => {
      if (!this.disposed) {
        this.snapshot = { ...this.snapshot, status: "killed" };
        this.emit(); this.scheduleReconnect();
      }
    };
    this.ws.onerror = () => this.ws?.close();
  }
  private scheduleReconnect() {
    if (this.disposed || this.reconnectTimer) return;
    this.reconnectTimer = setTimeout(() => {
      this.reconnectTimer = null; this.connect();
    }, this.backoffMs);
    this.backoffMs = Math.min(this.backoffMs * 2, 15000);
  }
  private emit() { for (const l of this.listeners) l(this.snapshot); }
  subscribe(listener: (s: EngineSnapshot) => void) {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  }
  getSnapshot() { return this.snapshot; }
  kill() { /* real server: not controllable from the browser — UI disables this */ }
  restartAndReplay() { /* reconnect attempt only */
    if (!this.ws || this.ws.readyState === WebSocket.CLOSED) this.connect();
  }
  takeSnapshot() {
    if (this.ws?.readyState === WebSocket.OPEN)
      this.ws.send(JSON.stringify({ type: "snapshot" }));
  }
  dispose() {
    this.disposed = true;
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    this.ws?.close();
  }
}
