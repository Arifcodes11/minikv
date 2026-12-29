"use client";

import { useMemo, useState } from "react";
import { formatNumber, keyMatchesSearch } from "@/lib/format";
import { REPLAY_STEPS, type EngineSnapshot, type WalEntry } from "@/lib/types";

/* ------------------------------------------------------------------ */
/* Shared bits                                                         */
/* ------------------------------------------------------------------ */

export function StatCard({
  label,
  value,
  dimmed,
}: {
  label: string;
  value: string;
  dimmed: boolean;
}) {
  return (
    <div
      className={`relative min-w-0 border border-line bg-card p-5 before:absolute before:left-0 before:top-0 before:h-[3px] before:w-10 before:bg-amber transition-opacity duration-500 sm:p-6 ${
        dimmed ? "opacity-40" : "opacity-100"
      }`}
    >
      <p className="eyebrow truncate">{label}</p>
      <p className="mt-3 text-3xl font-bold tracking-tight tabular-nums sm:text-4xl">{value}</p>
    </div>
  );
}

function WalLine({ entry, highlighted }: { entry: WalEntry; highlighted: boolean }) {
  return (
    <p
      className={`truncate font-mono text-[12px] leading-7 ${
        highlighted ? "text-amber-soft" : "text-faint"
      }`}
    >
      <span className="text-amber">{formatNumber(entry.lsn)}</span> {entry.op} {entry.key}
      {entry.detail ? ` ${entry.detail}` : ""} crc {entry.crcOk ? "ok" : "BAD"}
      {entry.fsyncMs !== undefined ? ` · fsync ${entry.fsyncMs.toFixed(1)}ms` : ""}
    </p>
  );
}

/* ------------------------------------------------------------------ */
/* Right rail: WAL live tail + recovery replay                         */
/* ------------------------------------------------------------------ */

export function RightRail({ snapshot }: { snapshot: EngineSnapshot }) {
  const { status, walTail, replay } = snapshot;
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <section
        aria-label="WAL live tail"
        className={`overflow-x-auto border border-line bg-card p-5 transition-opacity duration-500 ${
          status === "killed" ? "opacity-40" : "opacity-100"
        }`}
      >
        <div className="mb-3 flex items-baseline justify-between gap-4">
          <h2 className="font-mono text-xs tracking-[0.2em] text-ink">WAL · live tail</h2>
          <span className="font-mono text-xs text-faint">wal-000042.log</span>
        </div>
        <div aria-live="off">
          {walTail.slice(-6).map((entry, i, arr) => (
            <WalLine key={entry.lsn} entry={entry} highlighted={i === arr.length - 1} />
          ))}
        </div>
      </section>

      <section
        aria-label="Recovery replay"
        className="border border-amber/50 bg-card p-5 shadow-[0_0_32px_rgba(255,178,36,0.08)]"
      >
        <div className="flex items-baseline justify-between">
          <h2 className="font-mono text-xs tracking-[0.2em] text-ink">RECOVERY REPLAY</h2>
          <span className="font-mono text-xs text-muted tabular-nums">{replay.progress}%</span>
        </div>
        <div
          className="mt-4 h-2 overflow-hidden bg-line"
          role="progressbar"
          aria-valuenow={replay.progress}
          aria-valuemin={0}
          aria-valuemax={100}
          aria-label="Recovery replay progress"
        >
          <div
            className="h-full bg-amber shadow-[0_0_14px_rgba(255,178,36,0.8)] transition-[width] duration-150 ease-linear"
            style={{ width: `${replay.progress}%` }}
          />
        </div>
        <p className="mt-4 font-mono text-sm text-ink tabular-nums">
          {formatNumber(replay.recordsReplayed)} / {formatNumber(replay.recordsTotal)} records
          replayed
        </p>
        <ul className="mt-4 space-y-2.5 font-mono text-[13px]">
          {REPLAY_STEPS.map((step, i) => {
            const done = replay.activeStep > i || replay.progress >= 100;
            const active = replay.activeStep === i && replay.progress < 100;
            return (
              <li
                key={step}
                className={done || active ? "text-muted" : "text-faint"}
                aria-current={active ? "step" : undefined}
              >
                <span aria-hidden="true" className="mr-2.5 inline-block w-4 text-center">
                  {done ? (
                    "●"
                  ) : active ? (
                    <span className="spin-slow">◌</span>
                  ) : (
                    "○"
                  )}
                </span>
                <span className={active ? "text-ink" : undefined}>{step}</span>
              </li>
            );
          })}
        </ul>
        {status === "killed" ? (
          <p className="mt-4 text-sm text-muted">
            Server killed. Restart to replay the log and bring every key back.
          </p>
        ) : null}
      </section>
    </div>
  );
}

/* ------------------------------------------------------------------ */
/* Keys panel                                                          */
/* ------------------------------------------------------------------ */

export function KeysPanel({ snapshot }: { snapshot: EngineSnapshot }) {
  const [query, setQuery] = useState("");
  const { status, stats, keys } = snapshot;
  const unavailable = status !== "online";
  const visibleKeys = useMemo(
    () => keys.filter((k) => keyMatchesSearch(k.key, query)),
    [keys, query],
  );

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div className="grid grid-cols-2 gap-4 xl:grid-cols-3">
        <StatCard label="OPS / SEC" value={formatNumber(stats.opsPerSec)} dimmed={unavailable} />
        <StatCard label="KEYS" value={formatNumber(stats.keyCount)} dimmed={unavailable} />
        <StatCard label="ROLE" value={stats.role} dimmed={unavailable} />
        <StatCard label="EVICTIONS" value={formatNumber(stats.evictions)} dimmed={unavailable} />
        <StatCard
          label="WAL SIZE"
          value={`${Math.round(stats.walSizeMb)} MB`}
          dimmed={unavailable}
        />
        <StatCard
          label="SNAPSHOT LSN"
          value={formatNumber(stats.snapshotLsn)}
          dimmed={unavailable}
        />
      </div>

      <section
        aria-label="Keys"
        className="min-w-0 overflow-hidden border border-line bg-card"
      >
        <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-4 sm:px-6">
          <h2 className="font-mono text-xs tracking-[0.24em] text-ink">KEYS</h2>
          <label className="sr-only" htmlFor="key-search">
            Search keys, for example user:*
          </label>
          <input
            id="key-search"
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="search keys, e.g. user:*"
            className="w-full max-w-[260px] border border-line-2 bg-bg px-4 py-2 font-mono text-xs text-ink placeholder:text-faint"
          />
        </div>

        {unavailable ? (
          <p className="border-t border-line px-5 py-4 text-sm text-muted sm:px-6" role="status">
            {status === "killed"
              ? "Server is down — keys are safe on disk in the WAL, but unavailable until restart."
              : "Replaying the log — keys come back as recovery finishes."}
          </p>
        ) : null}

        <div
          className={`overflow-x-auto transition-opacity duration-500 ${
            unavailable ? "pointer-events-none opacity-35" : "opacity-100"
          }`}
          aria-hidden={unavailable}
        >
          <table className="w-full min-w-[560px] text-left">
            <thead>
              <tr className="border-y border-line font-mono text-[11px] tracking-[0.2em] text-faint">
                <th scope="col" className="px-5 py-3 font-normal sm:px-6">KEY</th>
                <th scope="col" className="px-4 py-3 font-normal">VALUE</th>
                <th scope="col" className="px-4 py-3 font-normal">TTL</th>
                <th scope="col" className="px-5 py-3 font-normal sm:px-6">TYPE</th>
              </tr>
            </thead>
            <tbody className="font-mono text-sm">
              {visibleKeys.map((entry) => (
                <tr key={entry.key} className="border-b border-line/60 last:border-0">
                  <td className="px-5 py-3.5 text-ink sm:px-6">{entry.key}</td>
                  <td className="max-w-[220px] truncate px-4 py-3.5 text-muted">{entry.value}</td>
                  <td className="px-4 py-3.5 tabular-nums text-muted">
                    {entry.ttlSeconds === null ? (
                      <span className="text-faint">none</span>
                    ) : (
                      <span className={entry.ttlSeconds <= 15 ? "text-amber" : undefined}>
                        {entry.ttlSeconds}s
                      </span>
                    )}
                  </td>
                  <td className="px-5 py-3.5 sm:px-6">
                    <span className="border border-amber/40 px-2 py-0.5 text-[11px] tracking-wider text-amber">
                      {entry.type}
                    </span>
                  </td>
                </tr>
              ))}
              {visibleKeys.length === 0 ? (
                <tr>
                  <td colSpan={4} className="px-5 py-8 text-center text-muted sm:px-6">
                    No keys match “{query}”. Try a prefix like user:*
                  </td>
                </tr>
              ) : null}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}

/* ------------------------------------------------------------------ */
/* WAL log panel                                                       */
/* ------------------------------------------------------------------ */

export function WalPanel({ snapshot }: { snapshot: EngineSnapshot }) {
  const { status, stats, walTail } = snapshot;
  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div className="grid grid-cols-2 gap-4 xl:grid-cols-4">
        <StatCard label="ACTIVE SEGMENT" value="wal-000042" dimmed={status === "killed"} />
        <StatCard
          label="CURRENT LSN"
          value={formatNumber(stats.currentLsn)}
          dimmed={status === "killed"}
        />
        <StatCard
          label="WAL SIZE"
          value={`${Math.round(stats.walSizeMb)} MB`}
          dimmed={status === "killed"}
        />
        <StatCard
          label="FSYNC P50"
          value={`${stats.fsyncP50Ms.toFixed(1)}ms`}
          dimmed={status === "killed"}
        />
      </div>

      <section aria-label="Write-ahead log" className="border border-line bg-card p-5 sm:p-6">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h2 className="font-mono text-xs tracking-[0.24em] text-ink">WRITE-AHEAD LOG</h2>
          <span className="font-mono text-xs text-faint">append · crc32 · fsync before +OK</span>
        </div>
        <div className="mt-4 overflow-x-auto">
          {[...walTail].reverse().map((entry, i) => (
            <WalLine key={entry.lsn} entry={entry} highlighted={i === 0} />
          ))}
        </div>
        <div className="mt-5 grid gap-3 border-t border-line pt-5 font-mono text-[13px] text-muted sm:grid-cols-3">
          <p>
            <span className="text-faint">sealed</span>
            <br />
            wal-000041.log
            <br />
            <span className="text-faint">lsn 4,001 to 8,000</span>
          </p>
          <p>
            <span className="text-faint">checkpoint</span>
            <br />
            snapshot-000040.snap
            <br />
            <span className="text-faint">state at lsn {formatNumber(stats.snapshotLsn)}</span>
          </p>
          <p>
            <span className="text-faint">active</span>
            <br />
            wal-000042.log
            <br />
            <span className="text-faint">lsn 9,001 and counting</span>
          </p>
        </div>
      </section>
    </div>
  );
}

/* ------------------------------------------------------------------ */
/* Snapshots panel                                                     */
/* ------------------------------------------------------------------ */

export function SnapshotsPanel({
  snapshot,
  onTakeSnapshot,
}: {
  snapshot: EngineSnapshot;
  onTakeSnapshot: () => void;
}) {
  const { status, snapshots, stats } = snapshot;
  return (
    <section aria-label="Snapshots" className="border border-line bg-card p-5 sm:p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="font-mono text-xs tracking-[0.24em] text-ink">SNAPSHOTS</h2>
          <p className="mt-1.5 text-sm text-muted">
            Full state dump every 10k ops. Once a snapshot covers a segment, that segment is
            deleted.
          </p>
        </div>
        <button
          type="button"
          onClick={onTakeSnapshot}
          disabled={status !== "online"}
          className="bg-amber px-4 py-2 text-sm font-semibold text-bg transition-opacity hover:opacity-85 disabled:cursor-not-allowed disabled:opacity-30"
        >
          Take snapshot now
        </button>
      </div>

      <div className="mt-5 overflow-x-auto">
        <table className="w-full min-w-[520px] text-left">
          <thead>
            <tr className="border-y border-line font-mono text-[11px] tracking-[0.2em] text-faint">
              <th scope="col" className="py-3 pr-4 font-normal">FILE</th>
              <th scope="col" className="px-4 py-3 font-normal">LSN</th>
              <th scope="col" className="px-4 py-3 font-normal">SIZE</th>
              <th scope="col" className="px-4 py-3 font-normal">CREATED</th>
              <th scope="col" className="py-3 pl-4 font-normal">STATE</th>
            </tr>
          </thead>
          <tbody className="font-mono text-sm">
            {snapshots.map((snap) => (
              <tr key={snap.file} className="border-b border-line/60 last:border-0">
                <td className="py-3.5 pr-4 text-ink">{snap.file}</td>
                <td className="px-4 py-3.5 tabular-nums text-muted">{formatNumber(snap.lsn)}</td>
                <td className="px-4 py-3.5 tabular-nums text-muted">{snap.sizeMb.toFixed(1)} MB</td>
                <td className="px-4 py-3.5 text-muted">{snap.createdAt}</td>
                <td className="py-3.5 pl-4">
                  <span
                    className={`border px-2.5 py-0.5 font-mono text-xs ${
                      snap.state === "current"
                        ? "border-amber bg-amber text-bg"
                        : "border-line-2 text-muted"
                    }`}
                  >
                    {snap.state}
                  </span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="mt-4 font-mono text-xs text-faint">
        manifest.json → latest snapshot lsn {formatNumber(stats.snapshotLsn)} · boot replays only
        records above it
      </p>
    </section>
  );
}

/* ------------------------------------------------------------------ */
/* Stats panel                                                         */
/* ------------------------------------------------------------------ */

export function StatsPanel({ snapshot }: { snapshot: EngineSnapshot }) {
  const { status, stats } = snapshot;
  const dimmed = status !== "online";
  const max = Math.max(...stats.opsHistory, 1);

  return (
    <div className="flex min-w-0 flex-col gap-4">
      <div className="grid grid-cols-2 gap-4 xl:grid-cols-3">
        <StatCard label="OPS / SEC" value={formatNumber(stats.opsPerSec)} dimmed={dimmed} />
        <StatCard label="CONNECTIONS" value={formatNumber(stats.connections)} dimmed={dimmed} />
        <StatCard label="MEMORY" value={`${stats.memoryMb} MB`} dimmed={dimmed} />
        <StatCard label="FSYNC P50" value={`${stats.fsyncP50Ms.toFixed(1)}ms`} dimmed={dimmed} />
        <StatCard label="EVICTIONS" value={formatNumber(stats.evictions)} dimmed={dimmed} />
        <StatCard label="ROLE" value={stats.role} dimmed={dimmed} />
      </div>

      <section
        aria-label="Operations per second chart"
        className={`relative min-w-0 border border-line bg-card p-5 before:absolute before:left-0 before:top-0 before:h-[3px] before:w-10 before:bg-amber transition-opacity duration-500 sm:p-6 ${
          dimmed ? "opacity-40" : "opacity-100"
        }`}
      >
        <div className="flex items-baseline justify-between">
          <h2 className="font-mono text-xs tracking-[0.24em] text-ink">OPS / SEC · LAST 36S</h2>
          <span className="font-mono text-xs text-faint">virtual thread per connection</span>
        </div>
        <div className="mt-6 flex h-36 items-end gap-1" aria-hidden="true">
          {stats.opsHistory.map((value, i) => (
            <div
              key={i}
              className={`flex-1 rounded-t-sm transition-[height] duration-500 ${
                i === stats.opsHistory.length - 1 ? "bg-amber shadow-[0_0_10px_rgba(255,178,36,0.8)]" : "bg-amber/30"
              }`}
              style={{ height: `${Math.max(6, (value / max) * 100)}%` }}
            />
          ))}
        </div>
        <div className="mt-5 grid gap-3 border-t border-line pt-5 text-sm text-muted sm:grid-cols-3">
          <p>
            <span className="font-mono text-xs text-faint">STORE</span>
            <br />
            ConcurrentHashMap + TTL index, {formatNumber(stats.keyCount)} keys
          </p>
          <p>
            <span className="font-mono text-xs text-faint">EXPIRY SWEEPER</span>
            <br />
            TTL scan every 100ms, evicts expired keys
          </p>
          <p>
            <span className="font-mono text-xs text-faint">METRICS GATEWAY</span>
            <br />
            WebSocket :8080 pushes stats + events to this dashboard
          </p>
        </div>
      </section>
    </div>
  );
}

/* ------------------------------------------------------------------ */
/* Settings panel                                                      */
/* ------------------------------------------------------------------ */

export function SettingsPanel({ isDemo }: { isDemo: boolean }) {
  const [fsyncPolicy, setFsyncPolicy] = useState("always");
  const [snapshotEvery, setSnapshotEvery] = useState("10000");
  const [sweeper, setSweeper] = useState(true);

  return (
    <section aria-label="Settings" className="border border-line bg-card p-5 sm:p-6">
      <h2 className="font-mono text-xs tracking-[0.24em] text-ink">SETTINGS</h2>
      <p className="mt-1.5 text-sm text-muted">
        Server configuration. These controls are wired to local state for the demo; they map to
        server flags once the Java backend lands.
      </p>

      <div className="mt-6 divide-y divide-line">
        <div className="flex flex-wrap items-center justify-between gap-3 py-4">
          <div>
            <p className="text-sm font-medium">fsync policy</p>
            <p className="mt-0.5 font-mono text-xs text-faint">--fsync · durability vs throughput</p>
          </div>
          <label className="sr-only" htmlFor="fsync-policy">
            fsync policy
          </label>
          <select
            id="fsync-policy"
            value={fsyncPolicy}
            onChange={(e) => setFsyncPolicy(e.target.value)}
            className="border border-line-2 bg-bg px-4 py-2 font-mono text-xs text-ink"
          >
            <option value="always">always — fsync before +OK</option>
            <option value="everysec">everysec — fsync each second</option>
            <option value="no">no — OS decides (unsafe)</option>
          </select>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 py-4">
          <div>
            <p className="text-sm font-medium">Snapshot interval</p>
            <p className="mt-0.5 font-mono text-xs text-faint">--snapshot-every · ops between dumps</p>
          </div>
          <label className="sr-only" htmlFor="snapshot-every">
            Snapshot interval in operations
          </label>
          <select
            id="snapshot-every"
            value={snapshotEvery}
            onChange={(e) => setSnapshotEvery(e.target.value)}
            className="border border-line-2 bg-bg px-4 py-2 font-mono text-xs text-ink"
          >
            <option value="1000">every 1,000 ops</option>
            <option value="10000">every 10,000 ops</option>
            <option value="100000">every 100,000 ops</option>
          </select>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 py-4">
          <div>
            <p className="text-sm font-medium">Expiry sweeper</p>
            <p className="mt-0.5 font-mono text-xs text-faint">TTL scan every 100ms</p>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={sweeper}
            aria-label="Expiry sweeper"
            onClick={() => setSweeper((v) => !v)}
            className={`relative h-7 w-12 rounded-full border transition-colors ${
              sweeper ? "border-amber bg-amber" : "border-line-2 bg-bg"
            }`}
          >
            <span
              aria-hidden="true"
              className={`absolute top-1/2 h-5 w-5 -translate-y-1/2 rounded-full transition-all ${
                sweeper ? "left-[24px] bg-bg" : "left-[3px] bg-muted"
              }`}
            />
          </button>
        </div>

        <div className="py-4">
          <p className="text-sm font-medium">Data source</p>
          <p className="mt-1.5 font-mono text-xs leading-6 text-faint">
            {isDemo
              ? "simulated demo data (src/lib/simulated-engine.ts)"
              : "live metrics gateway"}
            <br />
            NEXT_PUBLIC_MINIKV_WS_URL — set to ws://localhost:8080/metrics when the Java server is
            running
          </p>
        </div>
      </div>
    </section>
  );
}
