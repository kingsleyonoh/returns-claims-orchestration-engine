import type { Batch, BatchResult, GateResult, RuntimeConfig } from "../types.js";
import { validateContract } from "../result-contracts.js";
import { validateTdd } from "./tdd-validator.js";
import { needsE2e, validateE2e } from "./e2e-validator.js";
import { validateWiring } from "./wiring-validator.js";
import { validateSecrets } from "./secret-validator.js";
import { validatePaths } from "./path-validator.js";
import { validateCommandEvidence } from "./command-validator.js";
import { validateProjectChecks } from "./project-check-validator.js";
import { validateBusinessLogic } from "./business-logic-validator.js";
import { validateArtifacts } from "./artifact-validator.js";

export async function validateAll(cwd: string, batch: Batch, result: BatchResult, config: RuntimeConfig): Promise<GateResult[]> {
  return [
    validateContract(result),
    validateTdd(result, config.gates.requireTdd && batch.type === "implement"),
    validateE2e(result, config.gates.requireE2eForEntrypoints && needsE2e(batch)),
    await validateWiring(cwd, batch, result, config.gates.requireWiring),
    validatePaths(result.filesChanged, config),
    await validateSecrets(cwd, result),
    await validateCommandEvidence(cwd, result),
    config.gates.requireProjectLocalChecks ? await validateProjectChecks(cwd, result) : { name: "project-local-checks", passed: true, flags: [] },
    config.gates.requireBusinessLogicEvidence ? validateBusinessLogic(batch, result) : { name: "business-logic", passed: true, flags: [] },
    config.gates.requireArtifactUniqueness ? await validateArtifacts(cwd, result) : { name: "artifacts", passed: true, flags: [] }
  ];
}

export function gatesPassed(gates: GateResult[]): boolean {
  return gates.every((gate) => gate.passed);
}
