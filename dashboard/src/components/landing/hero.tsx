"use client";

import { useEffect, useRef } from "react";
import Link from "next/link";
import gsap from "gsap";
import { ScrollTrigger } from "gsap/ScrollTrigger";
import { SiteNav } from "@/components/site-nav";
import { DepthLayers } from "./starfield";

const DRIFTING_KEYS = [
  { label: "user:1 → alice", className: "left-[2%] top-[20%] hidden md:inline-flex", delay: "0s" },
  { label: "session:9f2 · ttl 3541s", className: "right-[2%] top-[20%] hidden lg:inline-flex", delay: "1.4s" },
  { label: "cart:204 → 3 items", className: "left-[5%] bottom-[34%] hidden lg:inline-flex", delay: "2.6s" },
  { label: "lock:job:77 · ttl 12s", className: "right-[5%] bottom-[38%] hidden md:inline-flex", delay: "0.8s" },
];

/** Key labels parked on the hash ring, like nodes on a consistent-hash ring. */
const RING_LABELS = [
  { label: "user:1", className: "left-[35%] top-[2.4%] -rotate-6 hidden sm:block" },
  { label: "cart:204", className: "right-[35%] top-[2.4%] rotate-6 hidden sm:block" },
  { label: "session:9f2", className: "left-[26%] top-[8.5%] -rotate-12 hidden md:block" },
  { label: "lock:job:77", className: "right-[26%] top-[8.5%] rotate-12 hidden md:block" },
];

/** Tick marks around the top arc of the hash ring. */
function ringTicks() {
  const ticks = [];
  for (let deg = -78; deg <= 78; deg += 6) {
    const rad = ((deg - 90) * Math.PI) / 180;
    const major = deg % 30 === 0;
    const r1 = major ? 438 : 452;
    const r2 = 470;
    ticks.push(
      <line
        key={deg}
        x1={500 + r1 * Math.cos(rad)}
        y1={500 + r1 * Math.sin(rad)}
        x2={500 + r2 * Math.cos(rad)}
        y2={500 + r2 * Math.sin(rad)}
        stroke={major ? "rgba(255,178,36,0.85)" : "rgba(255,178,36,0.4)"}
        strokeWidth={major ? 2.4 : 1.4}
      />,
    );
  }
  return ticks;
}

export function Hero() {
  const rootRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    gsap.registerPlugin(ScrollTrigger);
    const root = rootRef.current;
    if (!root) return;

    const ctx = gsap.context(() => {
      // Quiet intro, then the pinned forward pass takes over on scroll.
      gsap.from("[data-hero-intro]", {
        opacity: 0,
        y: 16,
        duration: 0.75,
        stagger: 0.09,
        ease: "power3.out",
        clearProps: "opacity,transform",
      });

      const actions = root.querySelector<HTMLElement>("[data-hero-actions]");
      const tl = gsap.timeline({
        defaults: { ease: "none" },
        scrollTrigger: {
          trigger: root,
          start: "top top",
          end: () => `+=${window.innerHeight * 0.95}`,
          scrub: 0.5,
          pin: true,
          anticipatePin: 1,
          invalidateOnRefresh: true,
          onUpdate: (self) => {
            if (actions) {
              actions.style.pointerEvents = self.progress > 0.04 ? "none" : "auto";
            }
          },
        },
      });

      // Eyebrow, subcopy, buttons, WAL track and scroll cue leave first.
      tl.fromTo(
        "[data-hero-fade-first]",
        { autoAlpha: 1, y: 0 },
        { autoAlpha: 0, y: -22, duration: 0.16, ease: "power1.out" },
        0,
      );
      tl.fromTo(
        "[data-drifting-key]",
        { autoAlpha: 1, scale: 1 },
        { autoAlpha: 0, scale: 1.5, duration: 0.3, ease: "power1.in" },
        0,
      );

      // The camera passes BETWEEN the headline lines: they separate
      // vertically, scale up and letter-spacing opens, fading in the
      // last third of the pass.
      tl.to(
        "[data-hero-line='1']",
        { y: () => -window.innerHeight * 0.18, duration: 1, ease: "power1.in" },
        0,
      );
      tl.to(
        "[data-hero-line='2']",
        { y: () => window.innerHeight * 0.18, duration: 1, ease: "power1.in" },
        0,
      );
      tl.to(
        "[data-hero-title]",
        {
          scale: () => (window.innerWidth < 640 ? 1.85 : 2.55),
          letterSpacing: "0.055em",
          duration: 1,
          ease: "power1.in",
        },
        0,
      );
      tl.to("[data-hero-title]", { opacity: 0, duration: 0.34, ease: "power1.in" }, 0.66);

      // Depth layers drift radially outward, near bokeh fastest.
      root.querySelectorAll<HTMLElement>("[data-depth-layer]").forEach((layer) => {
        const depth = Number(layer.dataset.depth ?? 0.3);
        tl.to(
          layer,
          {
            scale: 1 + depth * 1.7,
            opacity: layer.dataset.depthLayer === "near" ? 0.25 : 0.55,
            duration: 1,
            ease: "power1.in",
          },
          0,
        );
      });

      // Hash-ring horizon: rises into view as a foreground object, then
      // blurs, scales and sinks away below the camera.
      tl.fromTo(
        "[data-hash-ring]",
        { yPercent: 0, scale: 1, opacity: 0.95, filter: "blur(0px)", transformOrigin: "50% 0%" },
        { yPercent: -7, duration: 0.45, ease: "power1.out" },
        0,
      );
      tl.to(
        "[data-hash-ring]",
        {
          yPercent: 8.5,
          scale: 1.18,
          opacity: 0,
          filter: "blur(7px)",
          duration: 0.55,
          ease: "power1.in",
        },
        0.45,
      );
    }, root);

    // Slight mouse parallax on fine pointers (drifting key blocks only).
    const fine = window.matchMedia("(pointer: fine)").matches;
    const layers = root.querySelectorAll<HTMLElement>("[data-mouse-depth]");
    const setters = Array.from(layers).map((layer) => ({
      depth: Number(layer.dataset.mouseDepth ?? 8),
      x: gsap.quickTo(layer, "x", { duration: 0.7, ease: "power3.out" }),
      y: gsap.quickTo(layer, "y", { duration: 0.7, ease: "power3.out" }),
    }));
    const onMouse = (event: MouseEvent) => {
      const nx = event.clientX / window.innerWidth - 0.5;
      const ny = event.clientY / window.innerHeight - 0.5;
      setters.forEach(({ depth, x, y }) => {
        x(nx * depth);
        y(ny * depth);
      });
    };
    if (fine) window.addEventListener("mousemove", onMouse);

    return () => {
      if (fine) window.removeEventListener("mousemove", onMouse);
      ctx.revert();
    };
  }, []);

  return (
    <div ref={rootRef} className="blueprint relative overflow-hidden border-b border-line">
      {/* Three depth layers drifting radially outward on scroll. */}
      <DepthLayers seed={7} />
      <div
        aria-hidden="true"
        className="pointer-events-none absolute left-1/2 top-[38%] h-[520px] w-[820px] -translate-x-1/2 -translate-y-1/2 rounded-full opacity-25 blur-3xl"
        style={{ background: "radial-gradient(closest-side, rgba(255,178,36,0.5), transparent)" }}
      />

      {/* Hash-ring horizon: the foreground arc the camera passes over. */}
      <div
        aria-hidden="true"
        data-hash-ring
        className="pointer-events-none absolute left-1/2 aspect-square w-[min(165vw,1380px)] will-change-transform"
        style={{
          marginLeft: "calc(min(165vw, 1380px) / -2)",
          bottom: "calc(min(165vw, 1380px) * -0.93)",
        }}
      >
        <svg viewBox="0 0 1000 1000" className="h-full w-full">
          <circle
            cx="500"
            cy="500"
            r="470"
            fill="none"
            stroke="rgba(255,178,36,0.75)"
            strokeWidth="2"
          />
          <circle
            cx="500"
            cy="500"
            r="428"
            fill="none"
            stroke="rgba(255,178,36,0.22)"
            strokeWidth="1"
            strokeDasharray="3 9"
          />
          {ringTicks()}
          {/* Write head parked on the ring. */}
          <rect x="492" y="18" width="16" height="16" fill="#ffb224" />
        </svg>
        {RING_LABELS.map((item) => (
          <span
            key={item.label}
            className={`absolute border border-amber/35 bg-card/85 px-2 py-0.5 font-mono text-[10px] text-amber-soft ${item.className}`}
          >
            {item.label}
          </span>
        ))}
        <p className="absolute left-1/2 top-0 -translate-x-1/2 -translate-y-[190%] whitespace-nowrap font-mono text-[10px] tracking-[0.3em] text-amber/80 sm:text-[11px]">
          HASH RING · 12,481 KEYS · LSN 9,001
        </p>
      </div>

      <div className="relative z-10">
        <SiteNav />
        <section className="relative mx-auto flex min-h-[calc(100svh-76px)] max-w-6xl flex-col items-center justify-center px-5 pb-24 pt-10 text-center sm:px-8">
          {DRIFTING_KEYS.map((key) => (
            <span
              key={key.label}
              aria-hidden="true"
              data-drifting-key
              data-mouse-depth="18"
              className={`key-block absolute ${key.className}`}
              style={{ animationDelay: key.delay }}
            >
              {key.label}
            </span>
          ))}

          <div className="flex flex-col items-center">
            <p
              data-hero-intro
              data-hero-fade-first
              className="inline-flex items-center gap-2.5 border border-amber/40 bg-card/80 px-4 py-1.5 font-mono text-[11px] tracking-[0.3em] text-amber-soft"
            >
              <span className="h-1.5 w-1.5 bg-amber" aria-hidden="true" />
              KEY-VALUE STORE · JAVA 21 · WRITE-AHEAD LOG
            </p>
            <h1
              data-hero-title
              className="mt-9 text-[13vw] font-bold uppercase leading-[0.98] tracking-[-0.02em] will-change-transform sm:text-7xl lg:text-[96px]"
            >
              <span data-hero-intro data-hero-line="1" className="block will-change-transform">
                A key-value store
              </span>
              <span data-hero-intro data-hero-line="2" className="block will-change-transform">
                that{" "}
                <span className="text-amber" style={{ textShadow: "0 0 42px rgba(255,178,36,0.45)" }}>
                  remembers.
                </span>
              </span>
            </h1>
            <p
              data-hero-intro
              data-hero-fade-first
              className="mt-8 max-w-xl text-base leading-relaxed text-muted sm:text-lg"
            >
              Kill the process mid-write. MiniKV restarts, replays its log and
              comes back with every key.
            </p>
            <div
              data-hero-intro
              data-hero-fade-first
              data-hero-actions
              className="mt-9 flex flex-wrap items-center justify-center gap-3"
            >
              <a
                href="#journey"
                className="bg-amber px-6 py-3 text-sm font-semibold text-bg transition-opacity hover:opacity-85"
              >
                Fly the log
              </a>
              <Link
                href="/architecture"
                className="border border-line-2 bg-card/70 px-6 py-3 text-sm font-medium text-ink transition-colors hover:border-amber/60 hover:text-amber-soft"
              >
                Read the architecture
              </Link>
            </div>
          </div>

          {/* The WAL track with its travelling write head. */}
          <div data-hero-fade-first aria-hidden="true" className="relative mt-14 w-full max-w-3xl">
            <div className="wal-track w-full" />
            <span className="write-head absolute top-1/2 h-3.5 w-3.5 -translate-x-1/2 -translate-y-1/2 bg-amber shadow-[0_0_22px_rgba(255,178,36,0.9)]" />
            <div className="mt-3 flex justify-between font-mono text-[10px] tracking-[0.2em] text-faint">
              <span className="hidden sm:block">wal-000041.log · sealed</span>
              <span className="whitespace-nowrap text-amber">wal-000042.log · active</span>
              <span className="whitespace-nowrap">lsn 9,001</span>
            </div>
          </div>

          <p
            data-hero-fade-first
            className="mt-10 font-mono text-[11px] uppercase tracking-[0.3em] text-faint"
          >
            scroll = fly the log <span className="scroll-hint-arrow text-amber">↓</span>
          </p>
        </section>
      </div>
    </div>
  );
}
