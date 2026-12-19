"use client";

import { useEffect, useRef } from "react";
import Link from "next/link";
import gsap from "gsap";
import { ScrollTrigger } from "gsap/ScrollTrigger";
import { SiteNav } from "@/components/site-nav";
import { Starfield } from "./starfield";

const DRIFTING_KEYS = [
  { label: "user:1 → alice", className: "left-[2%] top-[20%] hidden md:inline-flex", delay: "0s" },
  { label: "session:9f2 · ttl 3541s", className: "right-[2%] top-[20%] hidden lg:inline-flex", delay: "1.4s" },
  { label: "cart:204 → 3 items", className: "left-[5%] bottom-[31%] hidden lg:inline-flex", delay: "2.6s" },
  { label: "lock:job:77 · ttl 12s", className: "right-[5%] bottom-[35%] hidden md:inline-flex", delay: "0.8s" },
];

export function Hero() {
  const rootRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    gsap.registerPlugin(ScrollTrigger);
    const root = rootRef.current;
    if (!root) return;

    const ctx = gsap.context(() => {
      // Star layers drift sideways at different speeds as you scroll —
      // you are travelling along the log, not down a page.
      root.querySelectorAll<HTMLElement>("[data-parallax]").forEach((layer) => {
        const depth = Number(layer.dataset.parallax ?? 0.2);
        gsap.to(layer, {
          xPercent: -14 * depth * 5,
          ease: "none",
          scrollTrigger: {
            trigger: root,
            start: "top top",
            end: "bottom top",
            scrub: 0.5,
          },
        });
      });
      gsap.to("[data-hero-copy]", {
        yPercent: -12,
        opacity: 0.25,
        ease: "none",
        scrollTrigger: {
          trigger: root,
          start: "top top",
          end: "bottom top",
          scrub: 0.5,
        },
      });
    }, root);

    // Slight mouse parallax on fine pointers.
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
      {/* Deep-space layers, wider than the viewport so they can travel. */}
      <div data-parallax="0.2" className="absolute inset-y-0 -left-[15%] w-[130%]">
        <Starfield seed={7} count={110} />
      </div>
      <div data-parallax="0.5" className="absolute inset-y-0 -left-[15%] w-[130%]">
        <Starfield seed={99} count={55} />
      </div>
      <div
        aria-hidden="true"
        className="pointer-events-none absolute left-1/2 top-[38%] h-[520px] w-[820px] -translate-x-1/2 -translate-y-1/2 rounded-full opacity-25 blur-3xl"
        style={{ background: "radial-gradient(closest-side, rgba(255,178,36,0.5), transparent)" }}
      />

      <div className="relative">
        <SiteNav />
        <section className="relative mx-auto flex min-h-[calc(100svh-76px)] max-w-6xl flex-col items-center justify-center px-5 pb-20 pt-10 text-center sm:px-8">
          {DRIFTING_KEYS.map((key) => (
            <span
              key={key.label}
              aria-hidden="true"
              data-mouse-depth="18"
              className={`key-block drift-x absolute ${key.className}`}
              style={{ animationDelay: key.delay }}
            >
              {key.label}
            </span>
          ))}

          <div data-hero-copy className="flex flex-col items-center">
            <p className="fade-up inline-flex items-center gap-2.5 border border-amber/40 bg-card/80 px-4 py-1.5 font-mono text-[11px] tracking-[0.3em] text-amber-soft">
              <span className="h-1.5 w-1.5 bg-amber" aria-hidden="true" />
              KEY-VALUE STORE · JAVA 21 · WRITE-AHEAD LOG
            </p>
            <h1
              className="fade-up mt-9 text-[13vw] font-bold uppercase leading-[0.98] tracking-[-0.02em] sm:text-7xl lg:text-[96px]"
              style={{ animationDelay: "80ms" }}
            >
              A key-value store
              <br />
              that{" "}
              <span className="text-amber" style={{ textShadow: "0 0 42px rgba(255,178,36,0.45)" }}>
                remembers.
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
                href="#journey"
                className="bg-amber px-6 py-3 text-sm font-semibold text-bg transition-opacity hover:opacity-85"
              >
                Travel the log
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
          <div aria-hidden="true" className="relative mt-16 w-full max-w-3xl">
            <div className="wal-track w-full" />
            <span className="write-head absolute top-1/2 h-3.5 w-3.5 -translate-x-1/2 -translate-y-1/2 bg-amber shadow-[0_0_22px_rgba(255,178,36,0.9)]" />
            <div className="mt-3 flex justify-between font-mono text-[10px] tracking-[0.2em] text-faint">
              <span className="hidden sm:block">wal-000041.log · sealed</span>
              <span className="whitespace-nowrap text-amber">wal-000042.log · active</span>
              <span className="whitespace-nowrap">lsn 9,001</span>
            </div>
          </div>

          <p className="mt-12 font-mono text-[11px] uppercase tracking-[0.3em] text-faint">
            scroll = travel the log <span className="scroll-hint-arrow text-amber">→</span>
          </p>
        </section>
      </div>
    </div>
  );
}
