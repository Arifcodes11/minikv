import type { Metadata } from "next";
import { DashboardApp } from "@/components/dashboard/dashboard-app";

export const metadata: Metadata = {
  title: "Dashboard",
  description:
    "MiniKV live dashboard: keys, WAL tail, snapshots, and the kill-and-replay recovery demo. Currently running on simulated demo data.",
};

export default function DashboardPage() {
  return <DashboardApp />;
}
