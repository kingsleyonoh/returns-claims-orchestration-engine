import { readText, writeText } from "./util/fs.js";
import type { BatchResult, GateResult } from "./types.js";

export function emptyResult(batch: number): BatchResult {
  return { schemaVersion: 1, agent: "implement", batch, status: "INVALID_RESULT", itemsCompleted: [], filesChanged: [], flags: [] };
}

export async function readBatchResult(file: string): Promise<BatchResult> {
  try {
    return JSON.parse(await readText(file)) as BatchResult;
  } catch {
    return emptyResult(extractBatch(file));
  }
}

export async function writeBatchResult(file: string, result: BatchResult): Promise<void> {
  await writeText(file, JSON.stringify(result, null, 2) + "\n");
}

export function validateContract(result: BatchResult): GateResult {
  const flags = [];
  if (result.schemaVersion !== 1) flags.push("INVALID_SCHEMA_VERSION");
  if (!result.status) flags.push("MISSING_STATUS");
  if (!Array.isArray(result.itemsCompleted)) flags.push("MISSING_ITEMS_COMPLETED");
  if (!Array.isArray(result.filesChanged)) flags.push("MISSING_FILES_CHANGED");
  if (!Array.isArray(result.flags)) flags.push("MISSING_FLAGS_ARRAY");
  if (result.status === "FAILURE" && !result.failureType) flags.push("FAILURE_WITHOUT_FAILURE_TYPE");
  if (result.commit !== null && result.commit !== undefined) flags.push("COMMIT_CLAIMED_BY_AGENT");
  if (result.projectLocalChecks && !Array.isArray(result.projectLocalChecks.triggered)) flags.push("INVALID_PROJECT_LOCAL_CHECKS_SHAPE");
  if (result.businessLogic && !Array.isArray(result.businessLogic.observablePaths)) flags.push("INVALID_BUSINESS_LOGIC_SHAPE");
  if (result.artifacts && !Array.isArray(result.artifacts)) flags.push("INVALID_ARTIFACTS_SHAPE");
  return { name: "contract", passed: flags.length === 0, flags };
}

function extractBatch(file: string): number {
  const match = /batch-(\d+)/.exec(file);
  return match ? Number(match[1]) : 0;
}
