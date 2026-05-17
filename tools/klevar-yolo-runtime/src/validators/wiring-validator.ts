import { exists } from "../util/fs.js";
import type { Batch, BatchResult, GateResult } from "../types.js";

export async function validateWiring(cwd: string, batch: Batch, result: BatchResult, required: boolean): Promise<GateResult> {
  if (!required) return { name: "wiring", passed: true, flags: [] };
  const requiresEntrypoint = batch.items.some((item) => ["[API]", "[UI]", "[JOB]", "[INTEGRATION]"].includes(item.tag));
  if (!requiresEntrypoint) return { name: "wiring", passed: true, flags: [] };
  const flags = [];
  if (!result.wiring?.required) flags.push("MISSING_WIRING_DECLARATION");
  if (!result.wiring?.entrypoints?.length) flags.push("NO_REACHABLE_ENTRYPOINTS");
  for (const entry of result.wiring?.entrypoints ?? []) {
    if (!entry.verifiedBy) {
      flags.push(`ENTRYPOINT_UNVERIFIED:${entry.path}`);
      continue;
    }
    if (looksLikeFile(entry.verifiedBy) && !(await exists(`${cwd}/${entry.verifiedBy}`))) {
      flags.push(`WIRING_VERIFIER_FILE_MISSING:${entry.verifiedBy}`);
    }
  }
  return { name: "wiring", passed: flags.length === 0, flags };
}

function looksLikeFile(value: string): boolean {
  return /[\\/]/.test(value) || /\.(test|spec|ts|tsx|js|jsx|py|go|rs|md|sh|ps1)$/i.test(value);
}
