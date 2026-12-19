import type { Metadata } from "next";
import { IBM_Plex_Mono, Inter } from "next/font/google";
import type { ReactNode } from "react";
import "./globals.css";

const inter = Inter({
  subsets: ["latin"],
  variable: "--font-inter",
  display: "swap",
});

const plexMono = IBM_Plex_Mono({
  subsets: ["latin"],
  weight: ["400", "500"],
  variable: "--font-plex-mono",
  display: "swap",
});

export const metadata: Metadata = {
  title: {
    default: "MiniKV — a key-value store that remembers",
    template: "%s · MiniKV",
  },
  description:
    "MiniKV is a small Redis-style key-value store in Java 21. Every write hits a write-ahead log on disk before memory, so kill -9 loses nothing. Live dashboard over WebSocket.",
  keywords: ["key-value store", "write-ahead log", "Java 21", "crash recovery", "MiniKV"],
  openGraph: {
    title: "MiniKV — a key-value store that remembers",
    description:
      "Kill the process mid-write. MiniKV restarts, replays its log and comes back with every key.",
    type: "website",
    siteName: "MiniKV",
  },
  twitter: {
    card: "summary",
    title: "MiniKV — a key-value store that remembers",
    description:
      "Kill the process mid-write. MiniKV restarts, replays its log and comes back with every key.",
  },
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="en" className={`${inter.variable} ${plexMono.variable}`}>
      <body>{children}</body>
    </html>
  );
}
