"use client";

import { useCallback, useEffect, useRef, useState } from "react";

interface TerminalLine {
  kind: "command" | "output" | "system";
  text: string;
}

const SCRIPT: TerminalLine[] = [
  { kind: "command", text: "minikv-cli SET user:1 alice" },
  { kind: "output", text: "+OK" },
  { kind: "command", text: "kill -9 $(pgrep minikv)" },
  { kind: "system", text: "[engine] process killed" },
  { kind: "command", text: "./minikv --data ./data" },
  { kind: "system", text: "[recovery] snapshot lsn 9,000 loaded · replaying 1 record" },
  { kind: "system", text: "[recovery] 12,481 keys restored in 212ms" },
  { kind: "command", text: "minikv-cli GET user:1" },
  { kind: "output", text: '"alice"' },
];

const TYPE_MS = 24;
const OUTPUT_PAUSE_MS = 300;

/**
 * Animated kill-and-replay terminal. Commands type out, output appears
 * line by line. Runs once when scrolled into view; respects
 * prefers-reduced-motion by showing the finished transcript immediately.
 */
export function DemoTerminal() {
  const [visibleLines, setVisibleLines] = useState(0);
  const [typedChars, setTypedChars] = useState(0);
  const [running, setRunning] = useState(false);
  const [runId, setRunId] = useState(0);
  const containerRef = useRef<HTMLDivElement>(null);
  const hasAutoRun = useRef(false);

  const start = useCallback(() => {
    setVisibleLines(0);
    setTypedChars(0);
    setRunning(true);
    setRunId((id) => id + 1);
  }, []);

  // Auto-run when the terminal first scrolls into view.
  useEffect(() => {
    const node = containerRef.current;
    if (!node) return;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (reduced) {
      setVisibleLines(SCRIPT.length);
      return;
    }
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries[0].isIntersecting && !hasAutoRun.current) {
          hasAutoRun.current = true;
          start();
          observer.disconnect();
        }
      },
      { threshold: 0.35 },
    );
    observer.observe(node);
    return () => observer.disconnect();
  }, [start]);

  // Typing engine.
  useEffect(() => {
    if (!running) return;
    if (visibleLines >= SCRIPT.length) {
      setRunning(false);
      return;
    }
    const line = SCRIPT[visibleLines];
    let timer: ReturnType<typeof setTimeout>;

    if (line.kind === "command" && typedChars < line.text.length) {
      timer = setTimeout(() => setTypedChars((c) => c + 1), TYPE_MS);
    } else {
      timer = setTimeout(
        () => {
          setVisibleLines((v) => v + 1);
          setTypedChars(0);
        },
        line.kind === "command" ? OUTPUT_PAUSE_MS : OUTPUT_PAUSE_MS + 160,
      );
    }
    return () => clearTimeout(timer);
  }, [running, visibleLines, typedChars, runId]);

  const finished = visibleLines >= SCRIPT.length;

  return (
    <div
      ref={containerRef}
      className="w-full border border-amber/25 bg-card/90 p-5 shadow-[0_0_44px_rgba(255,178,36,0.07)] text-left sm:p-8"
    >
      <div className="mb-5 flex items-center justify-between">
        <div className="flex gap-2" aria-hidden="true">
          <span className="h-2.5 w-2.5 bg-amber" />
          <span className="h-2.5 w-2.5 bg-line-2" />
          <span className="h-2.5 w-2.5 bg-line-2" />
        </div>
        <button
          type="button"
          onClick={start}
          className="border border-line-2 px-3.5 py-1.5 font-mono text-xs text-muted transition-colors hover:border-amber/60 hover:text-amber-soft"
        >
          {running ? "running…" : "replay demo"}
        </button>
      </div>

      <div
        className="min-h-[300px] font-mono text-[13px] leading-7 sm:text-sm sm:leading-8"
        role="log"
        aria-label="Terminal demo: set a key, kill the server, restart, read the key back"
      >
        {SCRIPT.slice(0, visibleLines).map((line, i) => (
          <p
            key={`${runId}-${i}`}
            className={
              line.kind === "command"
                ? "text-ink"
                : line.kind === "system"
                  ? "text-faint"
                  : "text-amber-soft"
            }
          >
            {line.kind === "command" ? <span className="text-amber">$ </span> : null}
            {line.text}
            {finished && i === SCRIPT.length - 1 ? (
              <span className="cursor-blink ml-1.5 inline-block h-4 w-2 translate-y-0.5 bg-amber" aria-hidden="true" />
            ) : null}
          </p>
        ))}
        {running && visibleLines < SCRIPT.length && SCRIPT[visibleLines].kind === "command" ? (
          <p className="text-ink">
            <span className="text-amber">$ </span>
            {SCRIPT[visibleLines].text.slice(0, typedChars)}
            <span className="cursor-blink ml-0.5 inline-block h-4 w-2 translate-y-0.5 bg-amber" aria-hidden="true" />
          </p>
        ) : null}
      </div>
    </div>
  );
}
