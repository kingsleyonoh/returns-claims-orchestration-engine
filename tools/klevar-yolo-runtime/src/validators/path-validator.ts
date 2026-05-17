import type { GateResult, RuntimeConfig } from "../types.js";

export function validatePaths(files: string[], config: RuntimeConfig): GateResult {
  const flags = [];
  for (const file of files) {
    if (matchesAny(file, config.policy.blockedPaths)) flags.push(`BLOCKED_PATH:${file}`);
    if (matchesAny(file, config.policy.protectedPaths) && !matchesAny(file, config.policy.allowedGeneratedPaths)) flags.push(`PROTECTED_PATH:${file}`);
  }
  return { name: "paths", passed: flags.length === 0, flags };
}

function matchesAny(file: string, patterns: string[]): boolean {
  return patterns.some((pattern) => matches(file, pattern));
}

function matches(file: string, pattern: string): boolean {
  if (pattern.endsWith("/")) return file.startsWith(pattern);
  if (pattern.includes("*")) return new RegExp(`^${pattern.replace(/[.+?^${}()|[\]\\]/g, "\\$&").replace(/\\\*/g, ".*")}$`).test(file);
  return file === pattern || file.startsWith(`${pattern}/`);
}
