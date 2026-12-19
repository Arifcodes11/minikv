import Link from "next/link";
import { Logo } from "./logo";

export function SiteNav() {
  return (
    <header className="mx-auto flex w-full max-w-6xl items-center justify-between px-5 py-5 sm:px-8">
      <Logo />
      <nav aria-label="Primary" className="flex items-center gap-5 text-sm text-muted sm:gap-8">
        <Link href="/architecture" className="hidden transition-colors hover:text-ink sm:inline">
          How it works
        </Link>
        <Link href="/dashboard" className="hidden transition-colors hover:text-ink sm:inline">
          Dashboard
        </Link>
        <a
          href="https://github.com/Arifcodes11"
          target="_blank"
          rel="noreferrer"
          className="hidden transition-colors hover:text-ink md:inline"
        >
          GitHub
        </a>
        <Link
          href="/dashboard"
          className="rounded-full bg-ink px-4 py-2 font-medium text-bg transition-opacity hover:opacity-85"
        >
          Get started
        </Link>
      </nav>
    </header>
  );
}
