import { loadConfig } from "./config.js";
import { buildBatchContext } from "./context-builder.js";
import { recordFailure, markReinforced } from "./failure-patterns.js";
import { reconcileInbox } from "./inbox-router.js";
import { writeGate, writeRuntimeGates, verifyPreviousBatchGates } from "./gates.js";
import { appendJournal } from "./journal.js";
import { parseProgress, selectBatch } from "./progress-parser.js";
import { tickProgressItems } from "./progress-updater.js";
import { readBatchResult, validateContract } from "./result-contracts.js";
import { runSubagent } from "./subagent-runner.js";
import { gatesPassed, validateAll } from "./validators/index.js";
import { createWorktree, mergeWorktree } from "./worktree-manager.js";
import { createCommit, nextBatchNumber } from "./util/git.js";
import type { AgentRole, Batch, BatchResult, RuntimeConfig, YoloScope } from "./types.js";

export async function runYolo(cwd: string, scope: YoloScope, dryRun: boolean): Promise<void> {
  const config = await loadConfig(cwd);
  const batch = await makeBatch(cwd, config, scope);
  if (batch.items.length === 0) return console.log("No remaining items in selected scope.");
  const missingGates = await verifyPreviousBatchGates(cwd, batch.number);
  if (missingGates.length) return rejectBatch(batch.number, [`MISSING_PREVIOUS_BATCH_GATES:${missingGates.join("|")}`]);
  console.log(`Selected batch ${batch.number}: ${batch.items.map((item) => item.title).join(" | ")}`);
  if (dryRun) return;
  const lease = await createWorktree(cwd, `batch-${String(batch.number).padStart(3, "0")}`, config.worktrees.enabled);
  const context = await buildBatchContext(lease.cwd, batch);
  const result = await runImplementationAgent(lease.cwd, batch, config, context);
  const gates = await validateAll(lease.cwd, batch, result, config);
  await writeRuntimeGates(lease.cwd, batch, gates);
  await appendJournal(cwd, batch, result, gates);
  if (!gatesPassed(gates)) return handleRejected(cwd, batch, result, gates.flatMap((gate) => gate.flags), config);
  if (config.gates.requireAdversarialValidation && !(await validateAdversarial(lease.cwd, batch, config, context))) return;
  if (!(await runJournalAgent(lease.cwd, batch, config, context))) return;
  await mergeWorktree(cwd, lease);
  await tickProgressItems(cwd, batch);
  await reconcileInbox(cwd, result);
  await writeGate(cwd, "closeout", `batch-${String(batch.number).padStart(3, "0")}`, "PASS", batch.number);
  const commit = await createCommit(cwd, `feat(yolo): complete batch ${String(batch.number).padStart(3, "0")}`);
  console.log(`Batch ${batch.number} passed and committed: ${commit}`);
}

async function makeBatch(cwd: string, config: RuntimeConfig, scope: YoloScope): Promise<Batch> {
  const items = await parseProgress(cwd);
  const scopeText = scope.mode === "count" ? `next ${scope.target}` : scope.mode === "phase" ? `phase ${scope.target}` : "full";
  const selected = selectBatch(items, config.maxBatchSize, scopeText);
  return { number: await nextBatchNumber(cwd), items: selected, type: classifyBatchType(selected) };
}

export function classifyBatchType(selected: Batch["items"]): Batch["type"] {
  return selected.length === 1 && isPhaseCloseoutAudit(selected[0]) ? "audit" : "implement";
}

function isPhaseCloseoutAudit(item: Batch["items"][number] | undefined): boolean {
  return item?.tag === "[AUDIT]" && /^Phase\s+\d+\s+close[- ]out\b/i.test(item.title);
}

async function runImplementationAgent(cwd: string, batch: Batch, config: RuntimeConfig, context: string): Promise<BatchResult> {
  const role: AgentRole = batch.type === "audit" ? "audit" : "implement";
  const promptFile = batch.type === "audit" ? ".agent/agents/yolo/yolo-subagent-audit-coverage.md" : ".agent/agents/yolo/yolo-subagent-implement.md";
  const suffix = batch.type === "audit" ? "audit" : "implement";
  return runSubagent({ id: `batch-${String(batch.number).padStart(3, "0")}-${suffix}`, role, promptFile, context, outputBase: `.yolo/batch-results/batch-${String(batch.number).padStart(3, "0")}-${suffix}`, cwd, route: config.models[role] });
}

async function validateAdversarial(cwd: string, batch: Batch, config: RuntimeConfig, context: string): Promise<boolean> {
  const validation = await runValidator(cwd, batch, config, context);
  const validationGate = validateContract(validation);
  if (validationGate.passed && validation.status === "SUCCESS") return true;
  rejectBatch(batch.number, [...validationGate.flags, ...(validation.flags ?? []), validation.failureType ?? "VALIDATOR_REJECTED"]);
  return false;
}

async function runJournalAgent(cwd: string, batch: Batch, config: RuntimeConfig, context: string): Promise<boolean> {
  const id = `batch-${String(batch.number).padStart(3, "0")}-journal`;
  const result = await runSubagent({ id, role: "journal", promptFile: ".agent/agents/yolo/yolo-subagent-journal.md", context, outputBase: `.yolo/batch-results/${id}`, cwd, route: config.models.journal });
  const contract = validateContract(result);
  await writeGate(cwd, "journal", `batch-${String(batch.number).padStart(3, "0")}`, contract.passed && result.status === "SUCCESS" ? "PASS" : "FAIL", batch.number, [...contract.flags, ...result.flags]);
  if (contract.passed && result.status === "SUCCESS") return true;
  rejectBatch(batch.number, [...contract.flags, ...result.flags, result.failureType ?? "JOURNAL_REJECTED"]);
  return false;
}

async function runValidator(cwd: string, batch: Batch, config: RuntimeConfig, context: string): Promise<BatchResult> {
  const id = `batch-${String(batch.number).padStart(3, "0")}-validate`;
  await runSubagent({ id, role: "validate", promptFile: ".agent/agents/yolo/yolo-subagent-validate.md", context, outputBase: `.yolo/batch-results/${id}`, cwd, route: config.models.validate });
  return readBatchResult(`${cwd}/.yolo/batch-results/${id}.json`);
}

async function handleRejected(cwd: string, batch: Batch, result: BatchResult, flags: string[], config: RuntimeConfig): Promise<void> {
  const update = await recordFailure(cwd, batch, { ...result, flags }, config.reinforcementThreshold);
  if (update?.thresholdReached && !update.reinforced) await runReinforcement(cwd, batch, flags, config, update.key);
  rejectBatch(batch.number, flags);
}

async function runReinforcement(cwd: string, batch: Batch, flags: string[], config: RuntimeConfig, key: string): Promise<void> {
  const id = `batch-${String(batch.number).padStart(3, "0")}-reinforce`;
  const context = [`# Reinforcement Trigger`, `Batch: ${batch.number}`, `Failure key: ${key}`, `Flags: ${flags.join(", ")}`].join("\n");
  const result = await runSubagent({ id, role: "validate", promptFile: ".agent/agents/yolo/yolo-subagent-reinforce.md", context, outputBase: `.yolo/batch-results/${id}`, cwd, route: config.models.validate });
  if (result.status === "SUCCESS") await markReinforced(cwd, key);
}

function rejectBatch(batchNumber: number, flags: string[]): void {
  console.error(`Batch ${batchNumber} rejected: ${flags.join(", ")}`);
  process.exitCode = 2;
}
