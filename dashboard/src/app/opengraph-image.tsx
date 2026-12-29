import { ImageResponse } from "next/og";

/**
 * MiniKV share card (1200x630), generated at build time with next/og so the
 * repository stays text-only. Amber-on-deep-ink identity: the write head
 * travelling the log over a hash-ring horizon. Deliberately not monochrome.
 */

export const alt =
  "MiniKV — a key-value store that remembers. Kill the process mid-write; it restarts, replays its write-ahead log and comes back with every key.";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

// Deterministic starfield so every render is identical.
function stars(count: number) {
  let seed = 42;
  const next = () => {
    seed = (seed * 1103515245 + 12345) % 2147483648;
    return seed / 2147483648;
  };
  return Array.from({ length: count }, (_, i) => ({
    key: i,
    left: Math.round(next() * 1200),
    top: Math.round(next() * 560),
    size: next() > 0.85 ? 3 : 2,
    opacity: 0.25 + next() * 0.65,
  }));
}

const BG = "#05070d";
const INK = "#f5efe4";
const FAINT = "#667085";
const AMBER = "#ffb224";

export default function OpenGraphImage() {
  return new ImageResponse(
    (
      <div
        style={{
          width: "100%",
          height: "100%",
          display: "flex",
          flexDirection: "column",
          position: "relative",
          overflow: "hidden",
          backgroundColor: BG,
          color: INK,
          fontFamily: "sans-serif",
          padding: "56px 72px",
        }}
      >
        {/* Starfield */}
        {stars(140).map((s) => (
          <div
            key={s.key}
            style={{
              position: "absolute",
              left: s.left,
              top: s.top,
              width: s.size,
              height: s.size,
              borderRadius: "50%",
              backgroundColor: INK,
              opacity: s.opacity,
            }}
          />
        ))}

        {/* Hash-ring horizon: concentric amber arcs rising from the bottom */}
        <div
          style={{
            position: "absolute",
            left: -160,
            bottom: -1380,
            width: 1520,
            height: 1520,
            borderRadius: "50%",
            border: `7px solid ${AMBER}`,
            display: "flex",
          }}
        />
        <div
          style={{
            position: "absolute",
            left: -110,
            bottom: -1380,
            width: 1420,
            height: 1420,
            borderRadius: "50%",
            border: "2px solid rgba(255,178,36,0.55)",
            display: "flex",
          }}
        />
        <div
          style={{
            position: "absolute",
            left: -60,
            bottom: -1380,
            width: 1320,
            height: 1320,
            borderRadius: "50%",
            border: "2px solid rgba(255,178,36,0.3)",
            display: "flex",
          }}
        />
        {/* Keys sitting on the ring */}
        {[
          { left: 250, bottom: 62 },
          { left: 440, bottom: 118 },
          { left: 760, bottom: 118 },
          { left: 960, bottom: 62 },
        ].map((d, i) => (
          <div
            key={i}
            style={{
              position: "absolute",
              left: d.left,
              bottom: d.bottom,
              width: 14,
              height: 14,
              borderRadius: "50%",
              backgroundColor: AMBER,
            }}
          />
        ))}

        {/* Eyebrow */}
        <div
          style={{
            display: "flex",
            fontFamily: "monospace",
            fontSize: 25,
            letterSpacing: 4,
            color: AMBER,
          }}
        >
          MINIKV&nbsp;&nbsp;·&nbsp;&nbsp;KEY-VALUE STORE&nbsp;&nbsp;·&nbsp;&nbsp;JAVA 21&nbsp;&nbsp;·&nbsp;&nbsp;WRITE-AHEAD LOG
        </div>

        {/* Headline */}
        <div
          style={{
            display: "flex",
            flexDirection: "column",
            marginTop: 44,
            fontSize: 88,
            fontWeight: 800,
            lineHeight: 1.05,
            letterSpacing: -1,
          }}
        >
          <div style={{ display: "flex" }}>A key-value store</div>
          <div style={{ display: "flex", color: AMBER }}>that remembers.</div>
        </div>

        {/* Subline */}
        <div
          style={{
            display: "flex",
            flexDirection: "column",
            marginTop: 30,
            fontSize: 32,
            lineHeight: 1.35,
            color: "#cfc9ba",
          }}
        >
          <div style={{ display: "flex" }}>
            Kill the process mid-write. It restarts, replays
          </div>
          <div style={{ display: "flex" }}>
            its log and comes back with every key.
          </div>
        </div>

        {/* WAL chain */}
        <div
          style={{
            display: "flex",
            marginTop: 38,
            fontFamily: "monospace",
            fontSize: 27,
            fontWeight: 700,
            color: INK,
          }}
        >
          SET&nbsp;&nbsp;→&nbsp;&nbsp;WAL&nbsp;&nbsp;→&nbsp;&nbsp;fsync&nbsp;&nbsp;→&nbsp;&nbsp;kill -9&nbsp;&nbsp;→&nbsp;&nbsp;replay
        </div>

        {/* Footer */}
        <div
          style={{
            display: "flex",
            flexDirection: "column",
            marginTop: 26,
            fontFamily: "monospace",
          }}
        >
          <div style={{ display: "flex", fontSize: 26, fontWeight: 700, color: AMBER }}>
            minikv.vercel.app
          </div>
          <div style={{ display: "flex", marginTop: 8, fontSize: 22, color: FAINT }}>
            crc32&nbsp;&nbsp;·&nbsp;&nbsp;snapshots&nbsp;&nbsp;·&nbsp;&nbsp;virtual threads&nbsp;&nbsp;·&nbsp;&nbsp;live dashboard
          </div>
        </div>

      </div>
    ),
    { ...size },
  );
}
