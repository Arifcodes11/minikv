"use client";

import { useEffect, useRef, useState } from "react";
import { createEngine } from "./simulated-engine";
import type { EngineSnapshot, MiniKVEngine } from "./types";

/**
 * React binding for the MiniKV data layer. Owns one engine instance for
 * the lifetime of the dashboard and re-renders on every snapshot push.
 */
export function useEngine(): { engine: MiniKVEngine; snapshot: EngineSnapshot } {
  const engineRef = useRef<MiniKVEngine | null>(null);
  if (engineRef.current === null) {
    engineRef.current = createEngine();
  }
  const engine = engineRef.current;
  const [snapshot, setSnapshot] = useState<EngineSnapshot>(() => engine.getSnapshot());

  useEffect(() => {
    const unsubscribe = engine.subscribe(setSnapshot);
    return () => {
      unsubscribe();
      engine.dispose();
    };
  }, [engine]);

  return { engine, snapshot };
}
