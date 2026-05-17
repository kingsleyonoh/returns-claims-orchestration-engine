import path from "node:path";
import { exists, readText, writeText } from "./util/fs.js";
import type { RuntimeConfig } from "./types.js";

export const defaultConfig: RuntimeConfig = {
  schemaVersion: 1,
  maxIterations: 50,
  maxBatchSize: 5,
  reinforcementThreshold: 3,
  worktrees: { enabled: true, keepOnFailure: true },
  policy: {
    blockedPaths: [".env", ".env.*", ".git/", "node_modules/", "*.pem", "*.key"],
    protectedPaths: [".agent/", ".yolo/runtime.config.json"],
    allowedGeneratedPaths: [".yolo/", "docs/build-journal/", "docs/progress.md"]
  },
  models: {
    master: { thinking: "xhigh", tools: ["read", "bash"] },
    implement: { thinking: "high", tools: ["read", "bash", "edit", "write"] },
    validate: { thinking: "xhigh", tools: ["read", "bash"] },
    journal: { thinking: "medium", tools: ["read", "edit", "write"] },
    audit: { thinking: "high", tools: ["read", "bash", "write"] },
    bugfix: { thinking: "high", tools: ["read", "bash", "edit", "write"] }
  },
  gates: {
    requireTdd: true,
    requireE2eForEntrypoints: true,
    requireWiring: true,
    requireAdversarialValidation: true,
    requireProjectLocalChecks: true,
    requireBusinessLogicEvidence: true,
    requireArtifactUniqueness: true
  }
};

export async function loadConfig(cwd: string): Promise<RuntimeConfig> {
  const file = path.join(cwd, ".yolo/runtime.config.json");
  if (!(await exists(file))) {
    await writeText(file, JSON.stringify(defaultConfig, null, 2) + "\n");
    return defaultConfig;
  }
  return mergeConfig(defaultConfig, JSON.parse(await readText(file)) as Partial<RuntimeConfig>);
}

function mergeConfig(base: RuntimeConfig, override: Partial<RuntimeConfig>): RuntimeConfig {
  return {
    ...base,
    ...override,
    worktrees: { ...base.worktrees, ...override.worktrees },
    policy: { ...base.policy, ...override.policy },
    gates: { ...base.gates, ...override.gates },
    models: { ...base.models, ...override.models }
  };
}
