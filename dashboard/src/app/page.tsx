import Link from "next/link";
import { DemoTerminal } from "@/components/demo-terminal";
import { Hero } from "@/components/landing/hero";
import { LogJourney } from "@/components/landing/log-journey";
import { ScrollProgress } from "@/components/landing/scroll-progress";
import { SmoothScroll } from "@/components/landing/smooth-scroll";
import { DepthLayers, Starfield } from "@/components/landing/starfield";

const FEATURES = [
  {
    coord: "SEGMENT 01 · WAL · FSYNC",
    title: "Write-ahead log",
    body: "Every write hits disk before it is acknowledged.",
  },
  {
    coord: "SEGMENT 02 · SNAPSHOT · LSN",
    title: "Snapshots",
    body: "Fast restarts. The log never grows forever.",
  },
  {
    coord: "SEGMENT 03 · JAVA 21",
    title: "Virtual threads",
    body: "One cheap thread per connection. Thousands at once.",
  },
  {
    coord: "SEGMENT 04 · NEXT.JS · WS",
    title: "Live dashboard",
    body: "Watch keys, the log, and the replay in real time.",
  },
];

const ORBIT_KEYS = [
  { label: "user:1", className: "left-[6%] top-[18%] hidden lg:inline-flex", tilt: "-6deg" },
  { label: "session:9f2", className: "right-[7%] top-[24%] hidden lg:inline-flex", tilt: "8deg" },
  { label: "ttl 54s", className: "bottom-[20%] left-[12%] hidden lg:inline-flex", tilt: "5deg" },
  { label: "cart:204", className: "bottom-[24%] right-[11%] hidden lg:inline-flex", tilt: "-7deg" },
];

export default function LandingPage() {
  return (
    <div className="min-h-screen">
      <SmoothScroll />
      <ScrollProgress />
      <div aria-hidden="true" className="film-grain" />
      <Hero />

      {/* Traverse beat: a short empty stretch of space after the hero pass,
          hash-ring horizon sinking away, before the log journey begins. */}
      <section
        aria-hidden="true"
        className="relative flex h-[52vh] items-center justify-center overflow-hidden"
      >
        <DepthLayers seed={2024} />
        <div className="relative flex flex-col items-center gap-4">
          <span className="block h-16 w-px bg-gradient-to-b from-transparent via-amber/50 to-transparent" />
          <p className="font-mono text-[10px] uppercase tracking-[0.4em] text-faint">
            traverse · wal-000042.log
          </p>
          <span className="block h-16 w-px bg-gradient-to-b from-transparent via-amber/50 to-transparent" />
        </div>
      </section>

      <LogJourney />

      {/* Demo terminal */}
      <section id="demo" className="blueprint relative overflow-hidden border-b border-line">
        <Starfield seed={31} count={50} />
        <div className="relative mx-auto flex max-w-4xl flex-col items-center px-5 py-20 text-center sm:px-8 sm:py-28">
          <p className="eyebrow">
            02 / <span className="text-amber">The demo</span>
          </p>
          <h2 className="mt-4 text-4xl font-bold uppercase tracking-[-0.02em] sm:text-6xl">
            Kill it. Watch it <span className="text-amber">return.</span>
          </h2>
          <div className="mt-12 w-full">
            <DemoTerminal />
          </div>
          <p className="mt-6 max-w-lg text-sm leading-relaxed text-faint">
            The write was fsynced to the log before{" "}
            <span className="font-mono text-amber-soft">+OK</span> was sent, so the
            crash had nothing to take. Try the interactive version on the{" "}
            <Link href="/dashboard" className="text-amber underline underline-offset-4 hover:opacity-80">
              dashboard
            </Link>
            .
          </p>
        </div>
      </section>

      {/* Features as log segments */}
      <section className="border-b border-line">
        <div className="mx-auto max-w-6xl px-5 py-16 sm:px-8 sm:py-20">
          <p className="eyebrow">
            03 / <span className="text-amber">Segments</span>
          </p>
          <div className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {FEATURES.map((feature) => (
              <article
                key={feature.title}
                className="group relative flex min-h-[220px] flex-col justify-between border border-line bg-card p-6 transition-all duration-300 hover:-translate-y-1 hover:border-amber/50"
              >
                <span
                  aria-hidden="true"
                  className="absolute left-0 top-0 h-[3px] w-10 bg-amber shadow-[0_0_12px_rgba(255,178,36,0.7)] transition-all duration-300 group-hover:w-full"
                />
                <p className="font-mono text-[10px] tracking-[0.26em] text-faint">
                  {feature.coord}
                </p>
                <div>
                  <h3 className="text-[22px] font-semibold tracking-tight">{feature.title}</h3>
                  <p className="mt-2 text-sm leading-relaxed text-muted">{feature.body}</p>
                </div>
              </article>
            ))}
          </div>
        </div>
      </section>

      {/* CTA with orbiting keys */}
      <section className="relative overflow-hidden border-b border-line">
        <Starfield seed={77} count={80} />
        <div
          aria-hidden="true"
          className="orbit-spin pointer-events-none absolute left-1/2 top-1/2 h-[560px] w-[560px] -translate-x-1/2 -translate-y-1/2 rounded-full border border-dashed border-amber/20"
        />
        <div
          aria-hidden="true"
          className="orbit-spin-rev pointer-events-none absolute left-1/2 top-1/2 h-[760px] w-[760px] -translate-x-1/2 -translate-y-1/2 rounded-full border border-line"
        />
        {ORBIT_KEYS.map((key) => (
          <span
            key={key.label}
            aria-hidden="true"
            className={`key-block float-block absolute ${key.className}`}
            style={{ "--tilt": key.tilt } as React.CSSProperties}
          >
            {key.label}
          </span>
        ))}
        <div className="relative mx-auto flex max-w-4xl flex-col items-center px-5 py-24 text-center sm:px-8 sm:py-32">
          <p className="inline-flex items-center gap-2 border border-line-2 bg-card/85 px-4 py-2 font-mono text-xs text-muted">
            <span className="text-amber">$</span> docker compose up minikv
            <span className="cursor-blink inline-block h-3.5 w-1.5 bg-amber" aria-hidden="true" />
          </p>
          <h2 className="mt-9 text-5xl font-bold uppercase leading-[1.02] tracking-[-0.02em] sm:text-7xl">
            Build a store that
            <br />
            never <span className="text-amber">forgets.</span>
          </h2>
          <div className="mt-10 flex flex-wrap items-center justify-center gap-3">
            <a
              href="https://github.com/Arifcodes11/minikv"
              target="_blank"
              rel="noreferrer"
              className="bg-amber px-6 py-3 text-sm font-semibold text-bg transition-opacity hover:opacity-85"
            >
              Star on GitHub
            </a>
            <Link
              href="/architecture"
              className="border border-line-2 bg-card/70 px-6 py-3 text-sm font-medium text-ink transition-colors hover:border-amber/60 hover:text-amber-soft"
            >
              Read the docs
            </Link>
          </div>
        </div>
      </section>

      <footer className="mx-auto flex w-full max-w-6xl flex-wrap items-center justify-between gap-3 px-5 py-7 text-sm sm:px-8">
        <span className="font-semibold tracking-tight">
          MiniKV <span className="ml-2 font-mono text-[10px] tracking-[0.24em] text-faint">wal-000042.log</span>
        </span>
        <span className="font-mono text-xs text-faint">Java 21 · WAL · Snapshots · Next.js</span>
      </footer>
    </div>
  );
}
