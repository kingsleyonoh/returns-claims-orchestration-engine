import path from "node:path";
import { runAgent } from "./agent-session.js";
import { readBatchResult } from "./result-contracts.js";
import { ensureDir, readText, writeText } from "./util/fs.js";
import type { BatchResult, SubagentInvocation } from "./types.js";

export async function runSubagent(invocation: SubagentInvocation): Promise<BatchResult> {
  await ensureRuntimeDirs(invocation.cwd);
  const prompt = await materializePrompt(invocation);
  const sessionFile = path.join(invocation.cwd, `.yolo/pi-sessions/${invocation.id}.jsonl`);
  const startedAt = new Date().toISOString();
  await writeManifest(invocation, { startedAt, status: "running" });
  await runAgent({ cwd: invocation.cwd, sessionFile, prompt, route: invocation.route });
  const resultFile = `${invocation.outputBase}.json`;
  const result = await readBatchResult(resultFile);
  await writeManifest(invocation, { startedAt, endedAt: new Date().toISOString(), status: result.status });
  return result;
}

async function ensureRuntimeDirs(cwd: string): Promise<void> {
  for (const rel of [".yolo/pi-sessions", ".yolo/subagent-prompts", ".yolo/subagent-runs", ".yolo/batch-results"]) {
    await ensureDir(path.join(cwd, rel));
  }
}

async function materializePrompt(invocation: SubagentInvocation): Promise<string> {
  const base = await readText(path.join(invocation.cwd, invocation.promptFile));
  const prompt = [header(invocation), base, resultContract(invocation), invocation.context].join("\n\n---\n\n");
  await writeText(path.join(invocation.cwd, `.yolo/subagent-prompts/${invocation.id}.prompt.md`), prompt);
  return prompt;
}

function header(invocation: SubagentInvocation): string {
  return `# Klevar YOLO Sub-Agent Invocation\n\nAgent: ${invocation.role}\nRun: ${invocation.id}\nOutput markdown: ${invocation.outputBase}.md\nOutput JSON: ${invocation.outputBase}.json`;
}

function resultContract(invocation: SubagentInvocation): string {
  return `# Required Machine Contract\n\nYou MUST write both output files before finishing:\n\n- ${invocation.outputBase}.md — human audit report\n- ${invocation.outputBase}.json — machine control contract\n\nThe JSON MUST match schemaVersion 1 with fields: agent, batch, status, itemsCompleted, filesChanged, tests, wiring, projectLocalChecks, businessLogic when business behavior is touched, artifacts for generated deliverables, inbox.handledTitles when inbox entries are handled, failureType when failed, flags, commit:null. Do not claim a commit; the runtime owns commits. If Active Project-Local Checks are present, report how many were evaluated and any triggered checks.`;
}

async function writeManifest(invocation: SubagentInvocation, data: Record<string, unknown>): Promise<void> {
  const { id: _discarded, ...rest } = invocation;
  await writeText(path.join(invocation.cwd, `.yolo/subagent-runs/${invocation.id}.json`), JSON.stringify({ id: invocation.id, ...rest, ...data }, null, 2));
}
