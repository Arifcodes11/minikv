import type { Metadata } from "next";
import Link from "next/link";
import { SiteNav } from "@/components/site-nav";

export const metadata: Metadata = {
  title: "Architecture",
  description:
    "How MiniKV works: log first, apply second, recover always. Write path, crash recovery, WAL record format, segments and snapshots.",
};

/* ------------------------------------------------------------------ */
/* Small building blocks                                               */
/* ------------------------------------------------------------------ */

function Box({
  title,
  detail,
  inverted = false,
  dashed = false,
  outlined = false,
}: {
  title: string;
  detail?: string;
  inverted?: boolean;
  dashed?: boolean;
  outlined?: boolean;
}) {
  return (
    <div
      className={`rounded-2xl border p-4 sm:p-5 ${
        inverted
          ? "border-ink bg-ink text-bg"
          : outlined
            ? "border-ink/80 bg-card text-ink"
            : dashed
              ? "border-dashed border-line-2 bg-card text-ink"
              : "border-line bg-card text-ink"
      }`}
    >
      <p className="text-[15px] font-semibold tracking-tight">{title}</p>
      {detail ? (
        <p
          className="mt-1 font-mono text-xs leading-5"
          style={{ color: inverted ? "#404040" : "#8c8c8c" }}
        >
          {detail}
        </p>
      ) : null}
    </div>
  );
}

function Arrow({ label, vertical = false }: { label?: string; vertical?: boolean }) {
  if (vertical) {
    return (
      <div className="flex items-center gap-2 py-1 pl-6" aria-hidden="true">
        <span className="text-faint">↓</span>
        {label ? <span className="font-mono text-[11px] text-faint">{label}</span> : null}
      </div>
    );
  }
  return (
    <div className="flex flex-col items-center justify-center gap-1 px-1" aria-hidden="true">
      {label ? (
        <span className="whitespace-nowrap font-mono text-[11px] text-faint">{label}</span>
      ) : null}
      <span className="text-faint">→</span>
    </div>
  );
}

function SectionHeading({
  eyebrow,
  title,
  sub,
}: {
  eyebrow: string;
  title: string;
  sub?: string;
}) {
  return (
    <div>
      <p className="eyebrow">{eyebrow}</p>
      <h2 className="mt-3 text-3xl font-bold tracking-[-0.03em] sm:text-5xl">{title}</h2>
      {sub ? <p className="mt-3 max-w-2xl leading-relaxed text-muted">{sub}</p> : null}
    </div>
  );
}

function StepCards({
  steps,
  invertedIndex,
  dashedIndex,
}: {
  steps: Array<{ title: string; detail: string }>;
  invertedIndex?: number[];
  dashedIndex?: number;
}) {
  return (
    <ol className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6">
      {steps.map((step, i) => {
        const inverted = invertedIndex?.includes(i) ?? false;
        const dashed = dashedIndex === i;
        return (
          <li
            key={step.title}
            className={`rounded-2xl border p-4 ${
              inverted
                ? "border-ink bg-ink text-bg"
                : dashed
                  ? "border-dashed border-line-2 bg-card"
                  : "border-line bg-card"
            }`}
          >
            <p
              className="font-mono text-xs"
              style={{ color: inverted ? "#737373" : "#737373" }}
            >
              {String(i + 1).padStart(2, "0")}
            </p>
            <p className="mt-2.5 font-semibold tracking-tight">{step.title}</p>
            <p
              className="mt-1 font-mono text-xs leading-5"
              style={{ color: inverted ? "#404040" : "#8c8c8c" }}
            >
              {step.detail}
            </p>
          </li>
        );
      })}
    </ol>
  );
}

/* ------------------------------------------------------------------ */
/* Page                                                                */
/* ------------------------------------------------------------------ */

export default function ArchitecturePage() {
  return (
    <div className="min-h-screen">
      <SiteNav />

      <main className="mx-auto max-w-6xl px-5 pb-24 sm:px-8">
        {/* 01 · System architecture */}
        <section aria-labelledby="arch-title" className="pt-10 sm:pt-16">
          <p className="eyebrow">MiniKV · 01 / System architecture</p>
          <h1
            id="arch-title"
            className="mt-4 text-4xl font-bold leading-[1.05] tracking-[-0.035em] sm:text-6xl"
          >
            Log first. Apply second. Recover always.
          </h1>
          <p className="mt-4 max-w-2xl text-base leading-relaxed text-muted sm:text-lg">
            Every component of the MiniKV server and how a single write moves between them. Java 21
            on the server, Next.js on the dashboard.
          </p>

          <div className="mt-12 grid items-start gap-4 lg:grid-cols-[200px_minmax(0,1fr)_220px]">
            {/* Clients */}
            <div className="flex flex-col gap-4">
              <Box title="redis-cli / nc" detail="text protocol" />
              <Box title="Java client" detail="TCP socket" />
              <p className="px-1 font-mono text-[11px] text-faint">RESP-lite over TCP →</p>
              <div className="hidden lg:block lg:pt-64">
                <Box title="Dashboard" detail="Next.js · WebSocket" />
              </div>
            </div>

            {/* Server */}
            <div className="rounded-3xl border border-dashed border-line-2 p-4 sm:p-6">
              <p className="eyebrow">MiniKV server · Java 21</p>

              <div className="mt-5 grid gap-4 md:grid-cols-2">
                <div>
                  <Box title="TCP listener :6380" detail="virtual thread per connection" />
                  <Arrow vertical />
                  <Box title="Protocol parser" detail="RESP-lite frames" />
                  <Arrow vertical />
                  <Box title="Command executor" detail="SET GET DEL INCR EXPIRE" />
                  <Arrow vertical label="2 · then apply" />
                  <Box title="In-memory store" detail="ConcurrentHashMap + TTL index" />
                  <Arrow vertical label="stats + events" />
                  <Box title="Metrics gateway" detail="WebSocket :8080" />
                </div>

                <div className="flex flex-col gap-4">
                  <div className="rounded-2xl border border-ink/80 bg-card p-4 sm:p-5">
                    <p className="text-[15px] font-semibold tracking-tight">Recovery on boot</p>
                    <ol className="mt-2 space-y-1 font-mono text-xs leading-5 text-muted">
                      <li>1 load latest snapshot</li>
                      <li>2 replay WAL after its lsn</li>
                      <li>3 verify crc32, drop torn tail</li>
                      <li>4 open for traffic</li>
                    </ol>
                  </div>
                  <div>
                    <p className="mb-1.5 font-mono text-[11px] text-faint">
                      ← 1 · log first, fsync →
                    </p>
                    <Box title="WAL writer" detail="append · crc32 · fsync" inverted />
                  </div>
                  <div>
                    <p className="mb-1.5 font-mono text-[11px] text-faint">dump →</p>
                    <Box title="Snapshotter" detail="dump every 10k ops" />
                  </div>
                  <div>
                    <p className="mb-1.5 font-mono text-[11px] text-faint">evicts expired keys</p>
                    <Box title="Expiry sweeper" detail="TTL scan every 100ms" dashed />
                  </div>
                </div>
              </div>
            </div>

            {/* Disk */}
            <div className="rounded-3xl border border-line bg-card p-4 sm:p-5">
              <p className="eyebrow">Disk · ./data</p>
              <div className="mt-4 flex flex-col gap-2.5 font-mono text-xs">
                <p className="whitespace-nowrap rounded-xl bg-ink px-3 py-2.5 text-bg">wal-000042.log</p>
                <p className="whitespace-nowrap rounded-xl border border-line-2 px-3 py-2.5 text-muted">
                  wal-000041.log
                </p>
                <p className="whitespace-nowrap rounded-xl border border-line-2 px-3 py-2.5 text-muted">
                  snapshot-000040.snap
                </p>
                <p className="whitespace-nowrap rounded-xl border border-dashed border-line-2 px-3 py-2.5 text-muted">
                  manifest.json
                </p>
              </div>
              <p className="mt-4 font-mono text-[11px] leading-5 text-faint">
                ⤺ replay source for recovery on boot
              </p>
            </div>
          </div>

          <div className="mt-4 lg:hidden">
            <Box title="Dashboard" detail="Next.js · WebSocket push from metrics gateway" />
          </div>
        </section>

        {/* 02 · Write path and recovery */}
        <section aria-labelledby="write-path-title" className="mt-24">
          <SectionHeading
            eyebrow="MiniKV · 02 / Write path and recovery"
            title="Why kill -9 loses nothing."
          />
          <h2 id="write-path-title" className="sr-only">
            Write path and recovery
          </h2>

          <div className="mt-10 rounded-3xl border border-line bg-card p-5 sm:p-7">
            <div className="mb-5 flex flex-wrap items-baseline justify-between gap-2">
              <p className="font-mono text-xs tracking-[0.18em] text-ink">
                A · WRITE PATH · SET user:1 alice
              </p>
              <p className="font-mono text-xs text-faint">white = the crash-safe point</p>
            </div>
            <StepCards
              invertedIndex={[2, 3]}
              steps={[
                { title: "Client sends", detail: "SET user:1 alice" },
                { title: "Parse", detail: "frame to command" },
                { title: "Append to WAL", detail: "lsn 9,001 · crc32" },
                { title: "fsync", detail: "durable on disk" },
                { title: "Apply to store", detail: "map.put(user:1)" },
                { title: "Reply", detail: "+OK" },
              ]}
            />
            <p className="mt-5 leading-relaxed text-muted">
              Crash before step 4: the client never saw +OK, so nothing was promised. Crash after
              step 4: the record is on disk and is replayed at boot.
            </p>
          </div>

          <div className="mt-4 rounded-3xl border border-ink/70 bg-card p-5 sm:p-7">
            <div className="mb-5 flex flex-wrap items-baseline justify-between gap-2">
              <p className="font-mono text-xs tracking-[0.18em] text-ink">
                B · CRASH RECOVERY · after kill -9
              </p>
              <p className="font-mono text-xs text-faint">runs automatically at every boot</p>
            </div>
            <StepCards
              invertedIndex={[2]}
              dashedIndex={3}
              steps={[
                { title: "Boot", detail: "empty heap" },
                { title: "Load snapshot", detail: "snapshot-000040 · lsn 9,000" },
                { title: "Replay WAL", detail: "records with lsn above 9,000" },
                { title: "Verify crc32", detail: "stop at torn tail" },
                { title: "Store rebuilt", detail: "12,481 keys" },
                { title: "Accept traffic", detail: ":6380 open" },
              ]}
            />
            <p className="mt-5 leading-relaxed text-muted">
              A half-written last record fails its checksum. Recovery stops there and truncates the
              log. Only writes that were never acknowledged are lost.
            </p>
          </div>

          <div className="mt-4 rounded-3xl border border-line bg-card p-5 sm:p-7">
            <div className="mb-5 flex flex-wrap items-baseline justify-between gap-2">
              <p className="font-mono text-xs tracking-[0.18em] text-ink">
                C · WAL RECORD FORMAT · one record on disk
              </p>
              <p className="font-mono text-xs text-faint">big-endian, append only</p>
            </div>
            <div className="flex flex-wrap gap-2 font-mono text-[13px]">
              {[
                { name: "magic", size: "1B", grow: false, dashed: false, inverted: false },
                { name: "lsn", size: "8B", grow: false, dashed: false, inverted: false },
                { name: "length", size: "4B", grow: false, dashed: false, inverted: false },
                { name: "op", size: "1B", grow: false, dashed: false, inverted: false },
                { name: "key len", size: "2B", grow: false, dashed: false, inverted: false },
                { name: "key bytes", size: "n", grow: true, dashed: true, inverted: false },
                { name: "val len", size: "4B", grow: false, dashed: false, inverted: false },
                { name: "value bytes", size: "m", grow: true, dashed: true, inverted: false },
                { name: "crc32", size: "4B", grow: false, dashed: false, inverted: true },
              ].map((field) => (
                <div
                  key={field.name}
                  className={`rounded-xl border px-4 py-3 text-center ${
                    field.grow ? "min-w-[140px] flex-1" : ""
                  } ${
                    field.inverted
                      ? "border-ink bg-ink font-semibold text-bg"
                      : field.dashed
                        ? "border-dashed border-line-2 text-muted"
                        : "border-line-2 text-ink"
                  }`}
                >
                  {field.name}
                  <span
                    className="mt-0.5 block text-[11px]"
                    style={{ color: field.inverted ? "#525252" : "#737373" }}
                  >
                    {field.size}
                  </span>
                </div>
              ))}
            </div>
            <p className="mt-5 leading-relaxed text-muted">
              The crc32 covers everything before it. A record that fails the checksum is a torn
              write and marks the end of the valid log.
            </p>
          </div>

          <div className="mt-4 rounded-3xl border border-line bg-card p-5 sm:p-7">
            <p className="mb-5 font-mono text-xs tracking-[0.18em] text-ink">
              D · SEGMENTS AND SNAPSHOTS
            </p>
            <div className="grid gap-3 font-mono text-sm sm:grid-cols-2 xl:grid-cols-4">
              <div className="rounded-2xl border border-line-2 p-4">
                <p className="text-xs text-faint">sealed</p>
                <p className="mt-2 text-ink">wal-000041.log</p>
                <p className="mt-1 text-xs text-muted">lsn 4,001 to 8,000</p>
              </div>
              <div className="rounded-2xl border border-ink bg-ink p-4 text-bg">
                <p className="text-xs" style={{ color: "#525252" }}>
                  checkpoint
                </p>
                <p className="mt-2 font-semibold">snapshot-000040.snap</p>
                <p className="mt-1 text-xs" style={{ color: "#404040" }}>
                  state at lsn 9,000
                </p>
              </div>
              <div className="rounded-2xl border border-ink/80 p-4">
                <p className="text-xs text-faint">active</p>
                <p className="mt-2 text-ink">wal-000042.log</p>
                <p className="mt-1 text-xs text-muted">lsn 9,001 and counting</p>
              </div>
              <div className="rounded-2xl border border-dashed border-line-2 p-4">
                <p className="text-xs text-faint">after a crash</p>
                <p className="mt-2 text-ink">torn tail</p>
                <p className="mt-1 text-xs text-muted">truncated at last good crc</p>
              </div>
            </div>
            <p className="mt-5 leading-relaxed text-muted">
              Once a snapshot covers a segment, that segment is deleted. Boot time depends on the
              snapshot plus the active segment, not on the whole history.
            </p>
          </div>
        </section>

        {/* CTA */}
        <section className="mt-20 flex flex-col items-center rounded-3xl border border-line bg-card px-6 py-14 text-center">
          <h2 className="text-3xl font-bold tracking-[-0.03em] sm:text-4xl">
            See it recover, live.
          </h2>
          <p className="mt-3 max-w-md text-muted">
            The dashboard runs the kill-and-replay cycle on simulated demo data until the Java
            server lands.
          </p>
          <div className="mt-7 flex flex-wrap justify-center gap-3">
            <Link
              href="/dashboard"
              className="rounded-full bg-ink px-6 py-3 text-sm font-medium text-bg transition-opacity hover:opacity-85"
            >
              Open the dashboard
            </Link>
            <Link
              href="/"
              className="rounded-full border border-line-2 px-6 py-3 text-sm font-medium transition-colors hover:border-faint"
            >
              Back to home
            </Link>
          </div>
        </section>
      </main>

      <footer className="mx-auto flex w-full max-w-6xl flex-wrap items-center justify-between gap-3 border-t border-line px-5 py-7 text-sm sm:px-8">
        <span className="font-semibold tracking-tight">MiniKV</span>
        <span className="font-mono text-xs text-faint">Java 21 · WAL · Snapshots · Next.js</span>
      </footer>
    </div>
  );
}
