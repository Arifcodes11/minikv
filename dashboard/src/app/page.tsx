import Link from "next/link";
import { DemoTerminal } from "@/components/demo-terminal";
import { SiteNav } from "@/components/site-nav";

const FEATURES = [
  {
    eyebrow: "WAL · FSYNC",
    title: "Write-ahead log",
    body: "Every write hits disk before it is acknowledged.",
    inverted: false,
  },
  {
    eyebrow: "SNAPSHOT · LSN",
    title: "Snapshots",
    body: "Fast restarts. The log never grows forever.",
    inverted: true,
  },
  {
    eyebrow: "JAVA 21",
    title: "Virtual threads",
    body: "One cheap thread per connection. Thousands at once.",
    inverted: false,
  },
  {
    eyebrow: "NEXT.JS · WS",
    title: "Live dashboard",
    body: "Watch keys, the log, and the replay in real time.",
    inverted: false,
  },
];

const FLOATING_PILLS = [
  { label: "user:1", className: "left-[6%] top-[16%] hidden lg:inline-flex", tilt: "-8deg", inverted: false },
  { label: "session:9f2", className: "right-[7%] top-[22%] hidden lg:inline-flex", tilt: "10deg", inverted: true },
  { label: "ttl 54s", className: "bottom-[18%] left-[12%] hidden lg:inline-flex border-dashed", tilt: "6deg", inverted: false },
  { label: "cart:204", className: "bottom-[22%] right-[11%] hidden lg:inline-flex", tilt: "-7deg", inverted: false },
];

export default function LandingPage() {
  return (
    <div className="min-h-screen">
      {/* Hero */}
      <div className="dot-grid border-b border-line">
        <SiteNav />
        <section className="mx-auto flex max-w-6xl flex-col items-center px-5 pb-24 pt-14 text-center sm:px-8 sm:pt-20">
          <p className="fade-up inline-flex items-center gap-2.5 rounded-full border border-line-2 px-4 py-1.5 font-mono text-[11px] tracking-[0.22em] text-muted">
            <span className="h-1.5 w-1.5 rounded-full bg-ink" aria-hidden="true" />
            KEY-VALUE STORE · JAVA 21 · WRITE-AHEAD LOG
          </p>
          <h1
            className="fade-up mt-9 text-[13.5vw] font-bold leading-[1.02] tracking-[-0.04em] sm:text-7xl lg:text-[92px]"
            style={{ animationDelay: "80ms" }}
          >
            A key-value store
            <br />
            <span className="mt-2 inline-block rounded-2xl bg-ink px-4 pb-2 text-bg sm:rounded-3xl sm:px-6">
              that remembers.
            </span>
          </h1>
          <p
            className="fade-up mt-8 max-w-xl text-base leading-relaxed text-muted sm:text-lg"
            style={{ animationDelay: "160ms" }}
          >
            Kill the process mid-write. MiniKV restarts, replays its log and
            comes back with every key.
          </p>
          <div
            className="fade-up mt-9 flex flex-wrap items-center justify-center gap-3"
            style={{ animationDelay: "240ms" }}
          >
            <a
              href="#demo"
              className="rounded-full bg-ink px-6 py-3 text-sm font-medium text-bg transition-opacity hover:opacity-85"
            >
              Run the demo
            </a>
            <Link
              href="/architecture"
              className="rounded-full border border-line-2 px-6 py-3 text-sm font-medium text-ink transition-colors hover:border-faint"
            >
              Read the architecture
            </Link>
          </div>
        </section>
      </div>

      {/* Demo */}
      <section id="demo" className="border-b border-line">
        <div className="mx-auto flex max-w-4xl flex-col items-center px-5 py-20 text-center sm:px-8 sm:py-28">
          <p className="eyebrow">01 / The demo</p>
          <h2 className="mt-4 text-4xl font-bold tracking-[-0.03em] sm:text-6xl">
            Kill it. Watch it return.
          </h2>
          <div className="mt-12 w-full">
            <DemoTerminal />
          </div>
          <p className="mt-6 max-w-lg text-sm leading-relaxed text-faint">
            The write was fsynced to the log before <span className="font-mono text-muted">+OK</span> was
            sent, so the crash had nothing to take. Try the interactive version
            on the{" "}
            <Link href="/dashboard" className="text-ink underline underline-offset-4 hover:opacity-80">
              dashboard
            </Link>
            .
          </p>
        </div>
      </section>

      {/* Features */}
      <section className="border-b border-line">
        <div className="mx-auto grid max-w-6xl gap-4 px-5 py-16 sm:grid-cols-2 sm:px-8 sm:py-20 lg:grid-cols-4">
          {FEATURES.map((feature) => (
            <article
              key={feature.title}
              className={`flex min-h-[220px] flex-col justify-between rounded-3xl border p-6 transition-transform duration-300 hover:-translate-y-1 ${
                feature.inverted
                  ? "border-ink bg-ink text-bg"
                  : "border-line bg-card text-ink"
              }`}
            >
              <p
                className="font-mono text-[11px] tracking-[0.24em]"
                style={{ color: feature.inverted ? "#525252" : "#737373" }}
              >
                {feature.eyebrow}
              </p>
              <div>
                <h3 className="text-[22px] font-semibold tracking-tight">{feature.title}</h3>
                <p
                  className="mt-2 text-sm leading-relaxed"
                  style={{ color: feature.inverted ? "#404040" : "#a3a3a3" }}
                >
                  {feature.body}
                </p>
              </div>
            </article>
          ))}
        </div>
      </section>

      {/* CTA */}
      <section className="dot-grid relative overflow-hidden border-b border-line">
        {FLOATING_PILLS.map((pill) => (
          <span
            key={pill.label}
            aria-hidden="true"
            className={`float-pill absolute rounded-full border px-4 py-2 font-mono text-xs ${
              pill.inverted
                ? "border-ink bg-ink text-bg"
                : "border-line-2 bg-card text-muted"
            } ${pill.className}`}
            style={{ "--tilt": pill.tilt } as React.CSSProperties}
          >
            {pill.label}
          </span>
        ))}
        <div className="mx-auto flex max-w-4xl flex-col items-center px-5 py-24 text-center sm:px-8 sm:py-32">
          <p className="inline-flex items-center gap-2 rounded-full border border-line-2 bg-bg px-4 py-2 font-mono text-xs text-muted">
            <span className="text-faint">$</span> docker compose up minikv
            <span className="cursor-blink inline-block h-3.5 w-1.5 bg-ink" aria-hidden="true" />
          </p>
          <h2 className="mt-9 text-5xl font-bold leading-[1.05] tracking-[-0.035em] sm:text-7xl">
            Build a store that never forgets.
          </h2>
          <div className="mt-10 flex flex-wrap items-center justify-center gap-3">
            <a
              href="https://github.com/Arifcodes11"
              target="_blank"
              rel="noreferrer"
              className="rounded-full bg-ink px-6 py-3 text-sm font-medium text-bg transition-opacity hover:opacity-85"
            >
              Star on GitHub
            </a>
            <Link
              href="/architecture"
              className="rounded-full border border-line-2 px-6 py-3 text-sm font-medium text-ink transition-colors hover:border-faint"
            >
              Read the docs
            </Link>
          </div>
        </div>
      </section>

      <footer className="mx-auto flex w-full max-w-6xl flex-wrap items-center justify-between gap-3 px-5 py-7 text-sm sm:px-8">
        <span className="font-semibold tracking-tight">MiniKV</span>
        <span className="font-mono text-xs text-faint">Java 21 · WAL · Snapshots · Next.js</span>
      </footer>
    </div>
  );
}
