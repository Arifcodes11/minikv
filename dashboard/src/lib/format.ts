export function formatNumber(value: number): string {
  return value.toLocaleString("en-US");
}

export function formatUptime(totalSeconds: number): string {
  const days = Math.floor(totalSeconds / 86400);
  const hours = Math.floor((totalSeconds % 86400) / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (days > 0) return `${days}d ${String(hours).padStart(2, "0")}h`;
  if (hours > 0) return `${hours}h ${String(minutes).padStart(2, "0")}m`;
  return `${minutes}m ${String(seconds).padStart(2, "0")}s`;
}

/** Supports exact, substring, and `prefix:*` / `prefix*` wildcard search. */
export function keyMatchesSearch(key: string, rawQuery: string): boolean {
  const query = rawQuery.trim().toLowerCase();
  if (!query) return true;
  const lowerKey = key.toLowerCase();
  if (query.endsWith("*")) {
    return lowerKey.startsWith(query.slice(0, -1));
  }
  return lowerKey.includes(query);
}
