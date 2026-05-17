#!/usr/bin/env node
import { loadConfig } from "./config.js";
import { replayRun } from "./replay.js";
import { runYolo } from "./runtime.js";
import type { YoloScope } from "./types.js";

async function main(): Promise<void> {
  const args = process.argv.slice(2);
  if (args[0] === "replay" && args[1]) {
    const config = await loadConfig(process.cwd());
    await replayRun(process.cwd(), args[1], config.models.implement);
    return;
  }
  const dryRun = args[0] === "dry-run" || args.includes("--dry-run");
  const filtered = args.filter((arg) => arg !== "dry-run" && arg !== "--dry-run");
  const scope = parseScope(filtered);
  await runYolo(process.cwd(), scope, dryRun);
}

function parseScope(args: string[]): YoloScope {
  if (args.length === 0 || args[0] === "full") return { mode: "full" };
  if (args[0] === "resume") return { mode: "resume" };
  if (args[0] === "phase" && args[1]) return { mode: "phase", target: args[1] };
  if (args[0] === "next" && args[1]) return { mode: "count", target: args[1] };
  if (args[0] === "items") return { mode: "items", target: args.slice(1).join(" ") };
  throw new Error(`Unknown scope: ${args.join(" ")}`);
}

main().catch((error) => {
  console.error(error instanceof Error ? error.message : String(error));
  process.exitCode = 1;
});
