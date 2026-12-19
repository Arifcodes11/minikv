/**
 * Deterministic starfield of tiny key-blocks. Seeded so server and client
 * render identically (no hydration mismatch).
 */
function seeded(seed: number) {
  let s = seed;
  return () => {
    s = (s * 16807) % 2147483647;
    return (s - 1) / 2147483646;
  };
}

export function Starfield({
  seed = 42,
  count = 90,
  className = "",
  dataParallax,
}: {
  seed?: number;
  count?: number;
  className?: string;
  dataParallax?: string;
}) {
  const rand = seeded(seed);
  const stars = Array.from({ length: count }, (_, i) => {
    const r = rand();
    return {
      id: i,
      left: rand() * 100,
      top: rand() * 100,
      size: r > 0.92 ? 4 : r > 0.7 ? 3 : r > 0.35 ? 2 : 1,
      color:
        r > 0.9
          ? "rgba(255,178,36,0.9)"
          : r > 0.82
            ? "rgba(103,232,249,0.55)"
            : "rgba(245,239,228,0.5)",
      opacity: 0.25 + rand() * 0.75,
    };
  });
  return (
    <div
      aria-hidden="true"
      data-parallax={dataParallax}
      className={`pointer-events-none absolute inset-0 ${className}`}
    >
      {stars.map((star) => (
        <span
          key={star.id}
          className="absolute"
          style={{
            left: `${star.left}%`,
            top: `${star.top}%`,
            width: star.size,
            height: star.size,
            background: star.color,
            opacity: star.opacity,
          }}
        />
      ))}
    </div>
  );
}

const SHARD_LABELS = ["user:1", "cart:204", "lsn 9,001", "crc ok", "session:9f2", "ttl 54s"];

/**
 * Three depth layers for the forward dolly, round and quiet — no streaks:
 * far tiny stars (slow), mid key-block shards (medium, slightly soft),
 * near large amber bokeh (fastest, blurred, fading at the edges).
 * Parents scale each [data-depth-layer] outward from the center on scroll,
 * so the layers drift radially past the camera at different speeds.
 */
export function DepthLayers({ seed = 42 }: { seed?: number }) {
  const randFar = seeded(seed);
  const far = Array.from({ length: 150 }, (_, i) => {
    const r = randFar();
    return {
      id: i,
      left: randFar() * 100,
      top: randFar() * 100,
      size: r > 0.9 ? 2.5 : r > 0.55 ? 1.8 : 1.2,
      color:
        r > 0.88
          ? "rgba(255,178,36,0.85)"
          : r > 0.8
            ? "rgba(103,232,249,0.45)"
            : "rgba(245,239,228,0.55)",
      opacity: 0.2 + randFar() * 0.7,
    };
  });

  const randMid = seeded(seed * 3 + 11);
  const mid = Array.from({ length: 26 }, (_, i) => ({
    id: i,
    left: randMid() * 100,
    top: randMid() * 100,
    width: 7 + randMid() * 16,
    label: i % 5 === 0 ? SHARD_LABELS[(i / 5) % SHARD_LABELS.length] : null,
    opacity: 0.25 + randMid() * 0.5,
    rotate: (randMid() - 0.5) * 24,
  }));

  const randNear = seeded(seed * 7 + 5);
  const near = Array.from({ length: 14 }, (_, i) => ({
    id: i,
    left: randNear() * 100,
    top: randNear() * 100,
    size: 44 + randNear() * 96,
    opacity: 0.1 + randNear() * 0.16,
  }));

  return (
    <>
      <div
        aria-hidden="true"
        data-depth-layer="far"
        data-depth="0.25"
        className="pointer-events-none absolute inset-0 will-change-transform"
      >
        {far.map((star) => (
          <span
            key={star.id}
            className="absolute rounded-full"
            style={{
              left: `${star.left}%`,
              top: `${star.top}%`,
              width: star.size,
              height: star.size,
              background: star.color,
              opacity: star.opacity,
            }}
          />
        ))}
      </div>
      <div
        aria-hidden="true"
        data-depth-layer="mid"
        data-depth="0.6"
        className="pointer-events-none absolute inset-0 will-change-transform"
      >
        {mid.map((shard) => (
          <span
            key={shard.id}
            className="absolute border border-amber/30 bg-card/60 font-mono text-[8px] leading-none text-amber-soft/80"
            style={{
              left: `${shard.left}%`,
              top: `${shard.top}%`,
              width: shard.label ? undefined : shard.width,
              height: shard.label ? undefined : 4,
              padding: shard.label ? "2px 4px" : 0,
              opacity: shard.opacity,
              transform: `rotate(${shard.rotate}deg)`,
              filter: "blur(0.5px)",
            }}
          >
            {shard.label}
          </span>
        ))}
      </div>
      <div
        aria-hidden="true"
        data-depth-layer="near"
        data-depth="1.15"
        className="pointer-events-none absolute inset-0 will-change-transform [mask-image:radial-gradient(ellipse_at_center,black_45%,transparent_92%)]"
      >
        {near.map((dot) => (
          <span
            key={dot.id}
            className="absolute rounded-full"
            style={{
              left: `${dot.left}%`,
              top: `${dot.top}%`,
              width: dot.size,
              height: dot.size,
              background:
                "radial-gradient(closest-side, rgba(255,178,36,0.55), rgba(255,178,36,0) 72%)",
              opacity: dot.opacity,
              filter: "blur(10px)",
            }}
          />
        ))}
      </div>
    </>
  );
}
