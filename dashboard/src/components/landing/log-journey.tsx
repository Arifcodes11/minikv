"use client";

import { useEffect, useRef, type ReactNode } from "react";
import gsap from "gsap";
import { ScrollTrigger } from "gsap/ScrollTrigger";
import { Starfield } from "./starfield";

/**
 * The main event: vertical scroll scrubs a horizontal journey along the
 * write-ahead log. The section pins; the track of five panels travels left
 * through space while star layers parallax behind it. A progress rail
 * counts the LSN up as you travel.
 *
 * Without JS or under prefers-reduced-motion the panels simply stack
 * vertically (see .journey-track in globals.css) — all content visible.
 */

function Panel({
  index,
  coord,
  title,
  body,
  children,
}: {
  index: string;
  coord: string;
  title: ReactNode;
  body: string;
  children: ReactNode;
}) {
  return (
    <article className="journey-panel">
      <p className="font-mono text-xs tracking-[0.34em] text-faint">
        <span className="text-amber">{index}</span> · {coord}
      </p>
      <h3 className="mt-4 text-[32px] font-bold uppercase sm:text-6xl leading-[1.02] tracking-[-0.02em]">
        {title}
      </h3>
      <p className="mt-5 max-w-md leading-relaxed text-muted">{body}</p>
      <div className="mt-8">{children}</div>
    </article>
  );
}

const BYTE_FIELDS = [
  { label: "magic", size: "1B" },
  { label: "lsn", size: "8B" },
  { label: "length", size: "4B" },
  { label: "op", size: "1B" },
  { label: "key", size: "n" },
  { label: "value", size: "m" },
  { label: "crc32", size: "4B" },
];

export function LogJourney() {
  const sectionRef = useRef<HTMLElement>(null);
  const trackRef = useRef<HTMLDivElement>(null);
  const barRef = useRef<HTMLDivElement>(null);
  const lsnRef = useRef<HTMLSpanElement>(null);
  const indexRef = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    gsap.registerPlugin(ScrollTrigger);
    const section = sectionRef.current;
    const track = trackRef.current;
    if (!section || !track) return;

    section.classList.add("journey-live");

    const distance = () => Math.max(0, track.scrollWidth - window.innerWidth);

    const ctx = gsap.context(() => {
      const scrub = {
        trigger: section,
        start: "top top",
        end: () => `+=${distance()}`,
        scrub: 0.5,
        invalidateOnRefresh: true,
      } as const;

      gsap.to(track, {
        x: () => -distance(),
        ease: "none",
        scrollTrigger: {
          ...scrub,
          pin: true,
          anticipatePin: 1,
          onUpdate: (self) => {
            const p = self.progress;
            if (barRef.current) {
              barRef.current.style.transform = `scaleX(${p})`;
            }
            if (lsnRef.current) {
              const lsn = 8996 + Math.round(p * 5);
              lsnRef.current.textContent = `LSN ${lsn.toLocaleString("en-US")}`;
            }
            if (indexRef.current) {
              const idx = Math.min(5, Math.floor(p * 5) + 1);
              indexRef.current.textContent = `0${idx} / 05`;
            }
          },
        },
      });

      // Background space travels slower than the log; foreground faster.
      gsap.to("[data-journey-stars='far']", {
        xPercent: -6,
        ease: "none",
        scrollTrigger: { ...scrub },
      });
      gsap.to("[data-journey-stars='near']", {
        xPercent: -16,
        ease: "none",
        scrollTrigger: { ...scrub },
      });
      gsap.to("[data-journey-blocks]", {
        xPercent: -38,
        ease: "none",
        scrollTrigger: { ...scrub },
      });
    }, section);

    return () => {
      ctx.revert();
      section.classList.remove("journey-live");
    };
  }, []);

  return (
    <section
      id="journey"
      ref={sectionRef}
      aria-label="The write journey: set, append, fsync, kill, replay"
      className="relative overflow-hidden border-b border-line"
    >
      <div data-journey-stars="far" className="absolute inset-y-0 -left-[10%] w-[120%]">
        <Starfield seed={1234} count={130} />
      </div>
      <div data-journey-stars="near" className="absolute inset-y-0 -left-[10%] w-[120%]">
        <Starfield seed={555} count={60} />
      </div>
      <div
        aria-hidden="true"
        data-journey-blocks
        className="pointer-events-none absolute inset-y-0 left-0 hidden w-[160%] md:block"
      >
        <span className="key-block absolute inline-flex left-[12%] top-[16%] opacity-60">rate:ip:10.0.0.4 → 41</span>
        <span className="key-block absolute inline-flex left-[38%] top-[78%] opacity-50">feature:dark → on</span>
        <span className="key-block absolute inline-flex left-[64%] top-[14%] opacity-60">session:11c · DEL</span>
        <span className="key-block absolute inline-flex left-[86%] top-[72%] opacity-50">snapshot-000040.snap</span>
      </div>

      <div className="pointer-events-none absolute inset-x-0 top-0 z-10 flex items-center justify-between px-5 py-6 sm:px-8">
        <p className="eyebrow">
          01 / <span className="text-amber">The log journey</span>
        </p>
        <p className="hidden font-mono text-[11px] tracking-[0.24em] text-faint sm:block">
          wal-000042.log · travelling →
        </p>
      </div>

      <div ref={trackRef} className="journey-track relative">
        <Panel
          index="01"
          coord="CLIENT → :6380"
          title={
            <>
              SET user:1
              <br />
              <span className="text-amber">alice</span>
            </>
          }
          body="A client sends one write over TCP. Nothing is promised yet — the reply only comes after the log is safe."
        >
          <div className="inline-block border border-line-2 bg-card/85 px-5 py-4 font-mono text-sm">
            <p className="text-faint">$ minikv-cli</p>
            <p className="mt-1 text-ink">
              SET <span className="text-amber-soft">user:1</span> alice
            </p>
          </div>
        </Panel>

        <Panel
          index="02"
          coord="APPEND · LSN 9,001"
          title={
            <>
              Append
              <br />
              to the WAL
            </>
          }
          body="Log first, apply second. The write becomes one checksummed record at the tail of the active segment."
        >
          <div className="flex flex-wrap gap-1.5" aria-hidden="true">
            {BYTE_FIELDS.map((field) => (
              <span
                key={field.label}
                className={`border px-3 py-2.5 text-center font-mono text-xs ${
                  field.label === "crc32"
                    ? "border-amber bg-amber font-semibold text-bg"
                    : "border-line-2 bg-card/85 text-muted"
                }`}
              >
                {field.label}
                <span className="block text-[10px] opacity-70">{field.size}</span>
              </span>
            ))}
          </div>
          <p className="mt-4 font-mono text-xs text-faint">lsn 9,001 · crc32 covers every byte before it</p>
        </Panel>

        <Panel
          index="03"
          coord="FSYNC · CRASH-SAFE POINT"
          title={
            <>
              <span className="text-amber">fsync.</span>
              <br />
              Now it is real.
            </>
          }
          body="The record is forced to disk before +OK is sent. Crash before this and nothing was promised; crash after it and the write is replayed at boot."
        >
          <div className="flex items-center gap-5">
            <span
              aria-hidden="true"
              className="fsync-pulse inline-block h-16 w-16 shrink-0 rounded-full bg-amber"
            />
            <div className="font-mono text-sm">
              <p className="text-amber-soft">durable on disk</p>
              <p className="mt-1 text-faint">fsync 0.4ms · then map.put(user:1) · then +OK</p>
            </div>
          </div>
        </Panel>

        <Panel
          index="04"
          coord="SIGKILL · NO WARNING"
          title={
            <span className="glitch inline-block text-danger">
              kill -9
            </span>
          }
          body="The process dies mid-flight. Memory is gone — every key, every counter. Only the log on disk survives."
        >
          <div className="relative inline-block border border-danger/50 bg-card/85 px-5 py-4 font-mono text-sm">
            <p className="text-faint">[engine] process killed</p>
            <p className="mt-1 text-muted">heap: empty · keys in memory: 0</p>
            <span
              aria-hidden="true"
              className="absolute -right-3 -top-3 rotate-6 border border-danger px-2 py-0.5 font-mono text-[10px] font-semibold tracking-[0.2em] text-danger"
            >
              PROCESS KILLED
            </span>
          </div>
        </Panel>

        <Panel
          index="05"
          coord="REPLAY · OPEN FOR TRAFFIC"
          title={
            <>
              Replay.
              <br />
              <span className="text-amber">“alice”</span> returns.
            </>
          }
          body="Boot loads the snapshot, replays the WAL past its LSN, verifies every crc32 and drops any torn tail. Then :6380 opens again."
        >
          <div className="max-w-md">
            <div className="h-2 overflow-hidden bg-line" aria-hidden="true">
              <div className="h-full w-full bg-amber shadow-[0_0_16px_rgba(255,178,36,0.7)]" />
            </div>
            <p className="mt-3 font-mono text-xs text-muted">
              9,000 / 9,000 records replayed · 12,481 keys restored in 212ms
            </p>
            <p className="mt-4 font-mono text-sm text-ink">
              $ GET user:1 → <span className="text-amber-soft">“alice”</span>
            </p>
          </div>
        </Panel>
      </div>

      {/* Progress rail: LSN counter + travel bar + panel index. */}
      <div className="absolute inset-x-0 bottom-0 z-10 flex items-center gap-4 px-5 pb-6 sm:px-8">
        <span ref={lsnRef} className="font-mono text-xs tabular-nums text-amber">
          LSN 8,996
        </span>
        <div className="relative h-px flex-1 bg-line-2" aria-hidden="true">
          <div
            ref={barRef}
            className="absolute inset-0 origin-left bg-amber shadow-[0_0_12px_rgba(255,178,36,0.8)]"
            style={{ transform: "scaleX(0)" }}
          />
        </div>
        <span ref={indexRef} className="font-mono text-xs tabular-nums text-muted">
          01 / 05
        </span>
      </div>
    </section>
  );
}
