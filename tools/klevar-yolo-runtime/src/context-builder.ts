import path from "node:path";
import { readdir } from "node:fs/promises";
import { exists, readText } from "./util/fs.js";
import { formatProjectChecks, loadProjectChecks } from "./project-checks.js";
import { formatInbox, readPendingInbox } from "./inbox-router.js";
import type { Batch } from "./types.js";

const CORE_RULES = [
  ".agent/rules/CODEBASE_CONTEXT.md",
  ".agent/rules/CODING_STANDARDS.md",
  ".agent/rules/CODING_STANDARDS_META.md",
  ".agent/rules/CODING_STANDARDS_TESTING.md",
  ".agent/rules/CODING_STANDARDS_TESTING_LOGIC.md",
  ".agent/rules/CODING_STANDARDS_TESTING_LIVE.md",
  ".agent/rules/CODING_STANDARDS_TESTING_E2E.md",
  ".agent/rules/CODING_STANDARDS_DOMAIN.md"
];

export async function buildBatchContext(cwd: string, batch: Batch): Promise<string> {
  const blocks = [`# Batch ${batch.number} Context`, "## Items", batch.items.map((i) => i.raw).join("\n")];
  blocks.push("## Progress Snapshot", await readIfPresent(cwd, "docs/progress.md"));
  blocks.push("## PRD", await findPrd(cwd));
  blocks.push("## Core Rules", await readMany(cwd, CORE_RULES));
  blocks.push("## Shared Foundation", await readFoundation(cwd));
  blocks.push("## Active Project-Local Checks", formatProjectChecks(await loadProjectChecks(cwd)));
  blocks.push("## Pending YOLO Inbox", formatInbox(await readPendingInbox(cwd)));
  return blocks.join("\n\n---\n\n");
}

async function readIfPresent(cwd: string, rel: string): Promise<string> {
  const file = path.join(cwd, rel);
  return (await exists(file)) ? readText(file) : `Missing: ${rel}`;
}

async function readMany(cwd: string, rels: string[]): Promise<string> {
  const parts = [];
  for (const rel of rels) parts.push(`### ${rel}\n${await readIfPresent(cwd, rel)}`);
  return parts.join("\n\n");
}

async function findPrd(cwd: string): Promise<string> {
  for (const rel of ["docs/PRD.md", "docs/prd.md", "PRD.md", "docs/PRD_TEMPLATE.md"]) {
    if (await exists(path.join(cwd, rel))) return `### ${rel}\n${await readText(path.join(cwd, rel))}`;
  }
  return "No PRD found.";
}

async function readFoundation(cwd: string): Promise<string> {
  const dir = path.join(cwd, ".agent/knowledge/foundation");
  if (!(await exists(dir))) return "No foundation directory.";
  const files = (await readdir(dir)).filter((name) => name.endsWith(".md"));
  return readMany(cwd, files.map((name) => `.agent/knowledge/foundation/${name}`));
}
