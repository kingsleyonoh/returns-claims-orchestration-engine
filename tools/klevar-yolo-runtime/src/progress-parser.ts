import { readText } from "./util/fs.js";
import type { ProgressItem } from "./types.js";

export async function parseProgress(cwd: string): Promise<ProgressItem[]> {
  const text = await readText(`${cwd}/docs/progress.md`);
  const lines = text.split(/\r?\n/);
  const items: ProgressItem[] = [];
  let phase = "Unphased";
  let inFence = false;
  for (const line of lines) {
    if (line.trim().startsWith("```")) {
      inFence = !inFence;
      continue;
    }
    if (inFence) continue;
    const phaseMatch = /^##\s+(Phase[^\n]+)/.exec(line);
    if (phaseMatch) phase = phaseMatch[1].trim();
    const item = /^- \[( |x|\/)\]\s+(\[[A-Z-]+\])\s+(.+)$/.exec(line);
    if (!item) continue;
    items.push({ raw: line, tag: item[2], title: item[3].trim(), phase, checked: item[1] === "x" });
  }
  return items;
}

export function selectBatch(items: ProgressItem[], maxBatchSize: number, scope: string): ProgressItem[] {
  const remaining = items.filter((item) => !item.checked);
  if (scope.startsWith("next ")) return remaining.slice(0, Number(scope.split(/\s+/)[1]) || 1);
  if (scope.startsWith("phase ")) return remaining.filter((item) => item.phase.toLowerCase().includes(`phase ${scope.split(/\s+/)[1]}`)).slice(0, maxBatchSize);
  return remaining.slice(0, maxBatchSize);
}
