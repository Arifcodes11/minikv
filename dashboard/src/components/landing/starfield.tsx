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
