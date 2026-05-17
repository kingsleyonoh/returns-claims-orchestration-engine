import path from "node:path";
import { exists, readText, writeText } from "./util/fs.js";
import type { BatchResult } from "./types.js";

export interface InboxEntry {
  title: string;
  priority: "HIGH" | "MEDIUM" | "LOW";
  body: string;
}

export async function readPendingInbox(cwd: string): Promise<InboxEntry[]> {
  const file = path.join(cwd, "docs/yolo-inbox.md");
  if (!(await exists(file))) return [];
  const text = await readText(file);
  const pending = text.split(/## Pending/i)[1]?.split(/## Handled/i)[0] ?? "";
  const chunks = pending.split(/\n(?=###\s+)/).filter((chunk) => chunk.trim().startsWith("###"));
  return chunks.map(parseEntry);
}

export function formatInbox(entries: InboxEntry[]): string {
  if (entries.length === 0) return "No pending inbox entries.";
  return entries.map((entry) => `### ${entry.title}\nPriority: ${entry.priority}\n${entry.body.trim()}`).join("\n\n");
}

export async function reconcileInbox(cwd: string, result: BatchResult): Promise<number> {
  const handled = result.inbox?.handledTitles ?? [];
  if (handled.length === 0) return 0;
  const file = path.join(cwd, "docs/yolo-inbox.md");
  if (!(await exists(file))) return 0;
  let text = await readText(file);
  let moved = 0;
  for (const title of handled) {
    const pattern = new RegExp(`\\n### ${escapeRegExp(title)}[\\s\\S]*?(?=\\n### |\\n## Handled|$)`, "i");
    const match = text.match(pattern);
    if (!match) continue;
    text = text.replace(match[0], "\n");
    const handledBlock = `\n### ${title} — handled ${new Date().toISOString().slice(0, 10)}\n**Handled by:** batch ${result.batch}\n**Approach taken:** runtime result marked this inbox entry handled.\n\n---\n`;
    text = text.replace(/(## Handled\s*)/i, `$1${handledBlock}`);
    moved += 1;
  }
  if (moved > 0) await writeText(file, text);
  return moved;
}

function parseEntry(chunk: string): InboxEntry {
  const title = chunk.match(/^###\s+(.+)$/m)?.[1]?.trim() ?? "Untitled inbox entry";
  const priority = /priority\s*:\s*high|urgent|block/i.test(chunk) ? "HIGH" : /priority\s*:\s*low|cosmetic|docs/i.test(chunk) ? "LOW" : "MEDIUM";
  return { title, priority, body: chunk };
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}
