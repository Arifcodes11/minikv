"use client";

import { useEffect, useRef, type ReactNode } from "react";
import gsap from "gsap";
import { ScrollTrigger } from "gsap/ScrollTrigger";
import { DepthLayers } from "./starfield";

/**
 * The main event, FRONT view: vertical scroll flies the camera forward
 * through the write-ahead log. The section pins; the five stages sit along
 * a z-axis tunnel facing the viewer. Each one starts far, small and dim at
 * the vanishing point, comes forward growing until it fills the view,
 * holds, then flies past the camera as the next stage emerges behind it.
 * Segment gates approach and pass; three depth layers (far stars,
 * mid shards, near bokeh) drift radially outward to sell the speed.
 *
 * Without JS or under prefers-reduced-motion the stages simply stack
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
    <article className="journey-panel" data-stage={index}>
      {/* HUD corner brackets framing the stage readout. */}
      <span aria-hidden="true" className="hud-corner left-0 top-0 border-l-2 border-t-2" />
      <span aria-hidden="true" className="hud-corner right-0 top-0 border-r-2 border-t-2" />
      <span aria-hidden="true" className="hud-corner bottom-0 left-0 border-b-2 border-l-2" />
      <span aria-hidden="true" className="hud-corner bottom-0 right-0 border-b-2 border-r-2" />
      <span
        aria-hidden="true"
        className="absolute bottom-2.5 right-4 font-mono text-[9px] tracking-[0.28em] text-faint"
      >
        FWD CAM · {index}/05
      </span>
      <span
        aria-hidden="true"
        className="absolute left-4 top-2.5 font-mono text-[9px] tracking-[0.28em] text-faint"
      >
        WAL-000042
      </span>
      <p className="font-mono text-xs tracking-[0.34em] text-faint">
        <span className="text-amber">{index}</span> · {coord}
      </p>
      <h3 className="mt-4 text-[32px] font-bold uppercase leading-[1.02] tracking-[-0.02em] sm:text-6xl">
        {title}
      </h3>
      <p className="mx-auto mt-5 max-w-md leading-relaxed text-muted">{body}</p>
      <div className="mt-8 flex flex-col items-center">{children}</div>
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

/** Key-blocks parked around the tunnel walls; they rush outward past camera. */
const TUNNEL_BLOCKS = [
  { label: "rate:ip:10.0.0.4 → 41", className: "left-[16%] top-[24%]", dx: -1, dy: -0.55 },
  { label: "feature:dark → on", className: "right-[15%] top-[30%]", dx: 1, dy: -0.4 },
  { label: "session:11c · DEL", className: "left-[19%] bottom-[26%]", dx: -1, dy: 0.55 },
  { label: "snapshot-000040.snap", className: "right-[17%] bottom-[22%]", dx: 1, dy: 0.65 },
];

/** Rectangular segment gates that approach and pass the camera. */
const GATES = [0, 1, 2, 3, 4, 5, 6, 7];

export function LogJourney() {
  const sectionRef = useRef<HTMLElement>(null);
  const barRef = useRef<HTMLDivElement>(null);
  const lsnRef = useRef<HTMLSpanElement>(null);
  const indexRef = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    gsap.registerPlugin(ScrollTrigger);
    const section = sectionRef.current;
    if (!section) return;

    section.classList.add("journey-live");

    const ctx = gsap.context(() => {
      const stages = gsap.utils.toArray<HTMLElement>("[data-stage]");
      const gates = gsap.utils.toArray<HTMLElement>("[data-gate]");
      const blocks = gsap.utils.toArray<HTMLElement>("[data-tunnel-block]");
      // Slight alternating offset so stages don't all sit on one dead-center
      // line; smaller on phones so text never leaves the viewport.
      const offset = () => (window.innerWidth < 640 ? 14 : 46);

      const tl = gsap.timeline({
        defaults: { ease: "none" },
        scrollTrigger: {
          trigger: section,
          start: "top top",
          end: () => `+=${window.innerHeight * 4.4}`,
          scrub: 0.5,
          pin: true,
          anticipatePin: 1,
          invalidateOnRefresh: true,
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

      stages.forEach((stage, i) => {
        const dir = i % 2 === 0 ? 1 : -1;
        const last = i === stages.length - 1;
        // Earlier stages fly past in FRONT of the next one emerging.
        gsap.set(stage, { xPercent: -50, yPercent: -50, zIndex: 20 - i });

        // Come forward: far / small / dim at the vanishing point -> full size.
        // The first stage is already part-way in when the pin engages.
        tl.fromTo(
          stage,
          {
            scale: i === 0 ? 0.42 : 0.16,
            opacity: i === 0 ? 0.45 : 0,
            x: () => dir * offset() * 0.6,
            y: () => (i % 2 === 0 ? 1 : -1) * offset() * 0.35,
          },
          {
            scale: 1,
            opacity: 1,
            x: () => dir * offset() * 0.35,
            y: 0,
            duration: 0.5,
            ease: "power2.out",
          },
          i,
        );
        // Hold at readable size, still drifting slowly toward camera.
        tl.to(
          stage,
          { scale: 1.07, x: () => dir * offset() * 0.2, duration: 0.32 },
          i + 0.5,
        );
        if (!last) {
          // Fly past the camera: scale beyond the viewport and fade out
          // while the next stage is already emerging behind it.
          tl.to(
            stage,
            {
              scale: 2.7,
              opacity: 0,
              x: () => dir * offset() * 2.4,
              y: () => (i % 2 === 0 ? -1 : 1) * offset(),
              duration: 0.38,
              ease: "power2.in",
            },
            i + 0.82,
          );
        }
      });

      // Segment gates: rectangular frames rushing from the vanishing point
      // out past the camera, staggered through the whole flight.
      gates.forEach((gate, i) => {
        gsap.set(gate, { xPercent: -50, yPercent: -50 });
        tl.fromTo(
          gate,
          { scale: 0.07, opacity: 0 },
          {
            keyframes: [
              { scale: 0.55, opacity: 0.65, duration: 0.55, ease: "power1.in" },
              { scale: 2.9, opacity: 0, duration: 0.5, ease: "power2.in" },
            ],
          },
          i * 0.52,
        );
      });

      // Three depth layers drift radially outward, round and quiet:
      // far stars slow, mid shards medium, near bokeh fastest.
      // Cycles repeat so layers keep passing instead of ending huge.
      const warp = (selector: string, peak: number, cycle: number, at: number) => {
        tl.fromTo(
          selector,
          { scale: 0.78, opacity: 0.5 },
          { scale: peak, opacity: 1, duration: cycle, ease: "power1.in" },
          at,
        );
      };
      warp("[data-depth-layer='far']", 1.5, 2.45, 0);
      warp("[data-depth-layer='far']", 1.5, 2.45, 2.45);
      warp("[data-depth-layer='mid']", 1.85, 1.65, 0);
      warp("[data-depth-layer='mid']", 1.85, 1.65, 1.65);
      warp("[data-depth-layer='mid']", 1.85, 1.6, 3.3);
      warp("[data-depth-layer='near']", 2.5, 1.25, 0);
      warp("[data-depth-layer='near']", 2.5, 1.25, 1.25);
      warp("[data-depth-layer='near']", 2.5, 1.25, 2.5);
      warp("[data-depth-layer='near']", 2.5, 1.15, 3.75);
      // Vanishing-point glow breathes brighter as we fly deeper.
      tl.fromTo(
        "[data-vanish-glow]",
        { scale: 0.8, opacity: 0.5 },
        { scale: 1.5, opacity: 0.95, duration: 4.9, ease: "none" },
        0,
      );

      // Key-blocks on the tunnel walls rush outward past the camera.
      blocks.forEach((block, i) => {
        const dx = Number(block.dataset.dx ?? 1);
        const dy = Number(block.dataset.dy ?? 0);
        const reach = () => window.innerWidth * 0.34;
        for (let cycle = 0; cycle < 3; cycle++) {
          tl.fromTo(
            block,
            { x: 0, y: 0, scale: 0.55, opacity: 0 },
            {
              keyframes: [
                { opacity: 0.75, duration: 0.25 },
                {
                  x: () => dx * reach(),
                  y: () => dy * reach(),
                  scale: 1.7,
                  opacity: 0,
                  duration: 1.0,
                  ease: "power2.in",
                },
              ],
            },
            cycle * 1.35 + i * 0.22,
          );
        }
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
      {/* Tunnel: perspective runway lines converging on the vanishing point. */}
      <svg
        aria-hidden="true"
        className="journey-tunnel pointer-events-none absolute inset-0 h-full w-full"
        viewBox="0 0 100 100"
        preserveAspectRatio="none"
      >
        {[
          [0, 0], [25, 0], [50, 0], [75, 0], [100, 0],
          [0, 100], [25, 100], [50, 100], [75, 100], [100, 100],
          [0, 25], [0, 50], [0, 75], [100, 25], [100, 50], [100, 75],
        ].map(([x, y]) => (
          <line
            key={`${x}-${y}`}
            x1={x}
            y1={y}
            x2={50}
            y2={50}
            stroke="rgba(255,178,36,0.09)"
            strokeWidth={0.14}
          />
        ))}
      </svg>
      <div
        aria-hidden="true"
        data-vanish-glow
        className="pointer-events-none absolute left-1/2 top-1/2 h-[340px] w-[340px] -translate-x-1/2 -translate-y-1/2 rounded-full opacity-60 blur-3xl"
        style={{
          background:
            "radial-gradient(closest-side, rgba(255,178,36,0.32), transparent)",
        }}
      />
      <DepthLayers seed={1234} />

      {/* Segment gates approaching the camera. */}
      <div aria-hidden="true" className="journey-gates pointer-events-none absolute inset-0">
        {GATES.map((gate) => (
          <span
            key={gate}
            data-gate
            className="absolute left-1/2 top-1/2 block h-[62%] w-[min(78vw,880px)] border border-amber/35 will-change-transform"
          />
        ))}
      </div>

      <div
        aria-hidden="true"
        data-journey-blocks
        className="pointer-events-none absolute inset-0 hidden md:block"
      >
        {TUNNEL_BLOCKS.map((block) => (
          <span
            key={block.label}
            data-tunnel-block
            data-dx={block.dx}
            data-dy={block.dy}
            className={`key-block absolute inline-flex opacity-0 will-change-transform ${block.className}`}
          >
            {block.label}
          </span>
        ))}
      </div>

      <div className="pointer-events-none absolute inset-x-0 top-0 z-30 flex items-center justify-between px-5 py-6 sm:px-8">
        <p className="eyebrow">
          01 / <span className="text-amber">The log journey</span>
        </p>
        <p className="hidden font-mono text-[11px] tracking-[0.24em] text-faint sm:block">
          wal-000042.log · flying forward ↓
        </p>
      </div>

      <div className="journey-track relative">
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
          <div className="inline-block border border-line-2 bg-card/85 px-5 py-4 text-left font-mono text-sm">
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
          <div className="flex flex-wrap justify-center gap-1.5" aria-hidden="true">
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
          <div className="flex flex-col items-center gap-4 text-center sm:flex-row sm:gap-5 sm:text-left">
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
          <div className="relative inline-block border border-danger/50 bg-card/85 px-5 py-4 text-left font-mono text-sm">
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
          <div className="w-full max-w-md">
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

      {/* Progress rail: LSN counter + flight bar + stage index. */}
      <div className="absolute inset-x-0 bottom-0 z-30 flex items-center gap-4 px-5 pb-6 sm:px-8">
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
