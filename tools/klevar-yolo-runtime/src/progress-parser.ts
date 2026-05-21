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
  if (scope.startsWith("next ")) {
    return sliceBeforeAudit(remaining, Number(scope.split(/\s+/)[1]) || 1);
  }
  if (scope.startsWith("phase ")) {
    const phaseItems = remaining.filter((item) =>
      item.phase.toLowerCase().includes(`phase ${scope.split(/\s+/)[1]}`));
    return sliceBeforeAudit(phaseItems, maxBatchSize);
  }
  return sliceBeforeAudit(remaining, maxBatchSize);
}

function sliceBeforeAudit(items: ProgressItem[], maxBatchSize: number): ProgressItem[] {
  const firstAuditIndex = items.findIndex((item) => item.tag === "[AUDIT]");
  if (firstAuditIndex === 0) return [items[0]];
  if (firstAuditIndex > 0) return items.slice(0, Math.min(maxBatchSize, firstAuditIndex));
  return items.slice(0, maxBatchSize);
}
