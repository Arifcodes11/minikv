import type { Metadata } from "next";
import { DashboardApp } from "@/components/dashboard/dashboard-app";

export const metadata: Metadata = {
  title: "Dashboard",
  description:
    "MiniKV live dashboard: keys, WAL tail, snapshots, and the kill-and-replay recovery demo. Simulated demo data by default; live Java backend via NEXT_PUBLIC_MINIKV_WS_URL.",
};

export default function DashboardPage() {
  return <DashboardApp />;
}
