import Link from "next/link";

export function LogoMark({ size = 32 }: { size?: number }) {
  return (
    <span
      aria-hidden="true"
      className="inline-flex shrink-0 items-center justify-center rounded-[4px] bg-amber font-bold text-bg shadow-[0_0_18px_rgba(255,178,36,0.45)]"
      style={{ width: size, height: size, fontSize: size * 0.5 }}
    >
      K
    </span>
  );
}

export function Logo({ href = "/" }: { href?: string }) {
  return (
    <Link href={href} className="inline-flex items-center gap-2.5" aria-label="MiniKV home">
      <LogoMark />
      <span className="text-[17px] font-semibold tracking-tight">MiniKV</span>
    </Link>
  );
}
