import type { BatchResult, GateResult, TestEvidence } from "../types.js";
import { execCommand } from "../util/process.js";

export async function validateCommandEvidence(cwd: string, result: BatchResult): Promise<GateResult> {
  const flags: string[] = [];
  const rerunTargets: Array<[string, TestEvidence | undefined]> = [
    ["green", result.tests?.green],
    ["regression", result.tests?.regression],
    ["e2e", result.tests?.e2e]
  ];
  for (const [phase, evidence] of rerunTargets) {
    if (!evidence?.command) continue;
    const run = await execCommand(evidence.command, cwd, 1000 * 60 * 20);
    if (run.exitCode !== 0) flags.push(`COMMAND_RERUN_FAILED:${phase}:${evidence.command}`);
  }
  return { name: "command-rerun", passed: flags.length === 0, flags };
}
