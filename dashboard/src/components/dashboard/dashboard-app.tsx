"use client";

import { useRef, useState } from "react";
import { Logo } from "@/components/logo";
import { formatUptime } from "@/lib/format";
import { useEngine } from "@/lib/use-engine";
import {
  KeysPanel,
  RightRail,
  SettingsPanel,
  SnapshotsPanel,
  StatsPanel,
  WalPanel,
} from "./panels";

const TABS = ["Keys", "WAL log", "Snapshots", "Stats", "Settings"] as const;
type Tab = (typeof TABS)[number];

export function DashboardApp() {
  const { engine, snapshot } = useEngine();
  const [activeTab, setActiveTab] = useState<Tab>("Keys");
  const tabRefs = useRef<Array<HTMLButtonElement | null>>([]);
  const { status, stats } = snapshot;

  const statusLabel =
    status === "online" ? "online"
    : status === "killed" ? (engine.isDemo ? "killed (SIGKILL)" : "disconnected")
    : engine.isDemo ? "replaying…" : "connecting…";

  function onTabKeyDown(event: React.KeyboardEvent, index: number) {
    let next: number | null = null;
    if (event.key === "ArrowDown" || event.key === "ArrowRight") {
      next = (index + 1) % TABS.length;
    } else if (event.key === "ArrowUp" || event.key === "ArrowLeft") {
      next = (index - 1 + TABS.length) % TABS.length;
    }
    if (next !== null) {
      event.preventDefault();
      setActiveTab(TABS[next]);
      tabRefs.current[next]?.focus();
    }
  }

  return (
    <div className="min-h-screen">
      {/* Top bar */}
      <header className="border-b border-line">
        <div className="flex flex-wrap items-center gap-x-5 gap-y-3 px-5 py-4 sm:px-8">
          <Logo />
          <p
            className="inline-flex items-center gap-2 border border-line-2 bg-card/70 px-3.5 py-1.5 font-mono text-xs text-muted"
            role="status"
            aria-live="polite"
          >
            <span
              aria-hidden="true"
              className={`h-1.5 w-1.5 rounded-full ${
                status === "online" ? "bg-amber shadow-[0_0_10px_rgba(255,178,36,0.9)]" : status === "replaying" ? "bg-cyan" : "bg-danger"
              }`}
            />
            {statusLabel} · localhost:6380 · {stats.role} · uptime {formatUptime(stats.uptimeSeconds)}
          </p>
          {engine.isDemo ? (
            <span className="border border-dashed border-amber/40 px-3 py-1.5 font-mono text-[11px] text-faint">
              demo data — backend not connected
            </span>
          ) : (
            <span className="border border-amber/50 px-3 py-1.5 font-mono text-[11px] text-amber">
              live backend — metrics gateway
            </span>
          )}
          <div className="ml-auto flex flex-wrap gap-3">
            <button
              type="button"
              onClick={() => engine.kill()}
              disabled={!engine.isDemo || status !== "online"}
              title={engine.isDemo ? undefined : "Real server: kill it from its host (kill -9), then watch it replay on restart"}
              className="border border-dashed border-danger/60 px-5 py-2.5 text-sm font-medium text-danger transition-colors hover:bg-danger/10 disabled:cursor-not-allowed disabled:opacity-30"
            >
              Kill server (SIGKILL)
            </button>
            <button
              type="button"
              onClick={() => engine.restartAndReplay()}
              disabled={status === "replaying"}
              className="bg-amber px-5 py-2.5 text-sm font-semibold text-bg shadow-[0_0_20px_rgba(255,178,36,0.35)] transition-opacity hover:opacity-85 disabled:cursor-not-allowed disabled:opacity-40"
            >
              {engine.isDemo
                ? status === "replaying" ? "Replaying…" : "Restart and replay"
                : "Reconnect"}
            </button>
          </div>
        </div>
      </header>

      <div className="grid grid-cols-[minmax(0,1fr)] lg:grid-cols-[220px_minmax(0,1fr)_360px]">
        {/* Sidebar tabs */}
        <nav aria-label="Dashboard sections" className="border-line px-3 py-4 lg:border-r lg:py-6">
          <div
            role="tablist"
            aria-orientation="vertical"
            className="flex gap-1 overflow-x-auto lg:flex-col lg:overflow-visible"
          >
            {TABS.map((tab, i) => (
              <button
                key={tab}
                ref={(el) => {
                  tabRefs.current[i] = el;
                }}
                type="button"
                role="tab"
                id={`tab-${tab}`}
                aria-selected={activeTab === tab}
                aria-controls={`panel-${tab}`}
                tabIndex={activeTab === tab ? 0 : -1}
                onClick={() => setActiveTab(tab)}
                onKeyDown={(e) => onTabKeyDown(e, i)}
                className={`whitespace-nowrap border-l-2 px-4 py-3 text-left text-[15px] transition-colors ${
                  activeTab === tab
                    ? "border-amber bg-amber/10 font-medium text-amber-soft"
                    : "border-transparent text-muted hover:bg-card hover:text-ink"
                }`}
              >
                {tab}
              </button>
            ))}
          </div>
        </nav>

        {/* Main panel */}
        <main className="min-w-0 px-5 py-5 sm:px-6 lg:py-6">
          <div
            role="tabpanel"
            id={`panel-${activeTab}`}
            aria-labelledby={`tab-${activeTab}`}
          >
            {activeTab === "Keys" ? <KeysPanel snapshot={snapshot} /> : null}
            {activeTab === "WAL log" ? <WalPanel snapshot={snapshot} /> : null}
            {activeTab === "Snapshots" ? (
              <SnapshotsPanel snapshot={snapshot} onTakeSnapshot={() => engine.takeSnapshot()} />
            ) : null}
            {activeTab === "Stats" ? <StatsPanel snapshot={snapshot} /> : null}
            {activeTab === "Settings" ? <SettingsPanel isDemo={engine.isDemo} /> : null}
          </div>
        </main>

        {/* Right rail */}
        <aside className="min-w-0 border-line px-5 pb-8 sm:px-6 lg:border-l lg:px-5 lg:py-6">
          <RightRail snapshot={snapshot} />
        </aside>
      </div>
    </div>
  );
}
