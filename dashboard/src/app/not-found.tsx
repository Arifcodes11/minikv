import Link from "next/link";
import { LogoMark } from "@/components/logo";

export default function NotFound() {
  return (
    <main className="blueprint flex min-h-screen flex-col items-center justify-center px-5 text-center">
      <LogoMark size={44} />
      <p className="eyebrow mt-8">404 · key not found</p>
      <h1 className="mt-4 font-mono text-2xl text-ink sm:text-3xl">
        GET /this-page → <span className="text-amber">(nil)</span>
      </h1>
      <p className="mt-4 max-w-sm leading-relaxed text-muted">
        This key was never written, so there is nothing in the log to replay.
      </p>
      <div className="mt-8 flex flex-wrap justify-center gap-3">
        <Link
          href="/"
          className="bg-amber px-6 py-3 text-sm font-semibold text-bg transition-opacity hover:opacity-85"
        >
          Back home
        </Link>
        <Link
          href="/dashboard"
          className="border border-line-2 px-6 py-3 text-sm font-medium transition-colors hover:border-amber/60 hover:text-amber-soft"
        >
          Open dashboard
        </Link>
      </div>
    </main>
  );
}
