import Link from "next/link";

export function LogoMark({ size = 32 }: { size?: number }) {
  return (
    <span
      aria-hidden="true"
      className="inline-flex shrink-0 items-center justify-center rounded-[9px] bg-ink font-bold text-bg"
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
