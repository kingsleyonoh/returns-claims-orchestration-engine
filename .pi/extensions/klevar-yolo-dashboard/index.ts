import type { ExtensionAPI } from "@earendil-works/pi-coding-agent";
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";

export default function (pi: ExtensionAPI) {
  pi.registerCommand("klevar-yolo", {
    description: "Run the hardened Klevar YOLO Pi SDK runtime. Usage: /klevar-yolo [dry-run] next 1 | phase 1 | full",
    handler: async (args, ctx) => {
      const output = runRuntime(ctx.cwd, args || "dry-run next 1");
      ctx.ui.notify(output, output.startsWith("ERROR") ? "error" : "info");
    }
  });

  pi.registerCommand("yolo-dry", {
    description: "Dry-run the next Klevar YOLO runtime batch",
    handler: async (args, ctx) => {
      const output = runRuntime(ctx.cwd, `dry-run ${args || "next 1"}`);
      ctx.ui.notify(output, output.startsWith("ERROR") ? "error" : "info");
    }
  });

  pi.registerCommand("yolo-replay", {
    description: "Replay a materialized Klevar YOLO sub-agent prompt. Usage: /yolo-replay batch-001-implement",
    handler: async (args, ctx) => {
      if (!args.trim()) {
        ctx.ui.notify("Usage: /yolo-replay batch-001-implement", "error");
        return;
      }
      const output = runRuntime(ctx.cwd, `replay ${args.trim()}`);
      ctx.ui.notify(output || `Replay queued for ${args.trim()}`, output.startsWith("ERROR") ? "error" : "info");
    }
  });

  pi.registerCommand("yolo-status", {
    description: "Show Klevar YOLO runtime status from .yolo manifests and journal",
    handler: async (_args, ctx) => {
      const root = ctx.cwd;
      const runsDir = join(root, ".yolo/subagent-runs");
      const journal = join(root, ".yolo/journal.md");
      const runs = existsSync(runsDir) ? readdirSync(runsDir).filter((file) => file.endsWith(".json")) : [];
      const latest = runs.sort().slice(-5).map((file) => summarizeRun(join(runsDir, file)));
      const tail = existsSync(journal) ? readFileSync(journal, "utf8").split(/\r?\n/).slice(-20).join("\n") : "No journal yet.";
      ctx.ui.notify(["Klevar YOLO Runtime", "", "Recent runs:", ...latest, "", "Journal tail:", tail].join("\n"), "info");
    }
  });
}

function runRuntime(cwd: string, args: string): string {
  const runtime = join(cwd, "tools/klevar-yolo-runtime");
  const cli = join(runtime, "dist/cli.js");
  if (!existsSync(runtime)) return "ERROR: tools/klevar-yolo-runtime not found. Sync this project with the latest template first.";
  try {
    if (!existsSync(join(runtime, "node_modules"))) execFileSync("npm", ["ci"], { cwd: runtime, stdio: "pipe" });
    if (!existsSync(cli)) execFileSync("npm", ["run", "build"], { cwd: runtime, stdio: "pipe" });
    return execFileSync("node", [cli, ...splitArgs(args)], { cwd, encoding: "utf8", stdio: "pipe" });
  } catch (error) {
    const err = error as { stdout?: Buffer | string; stderr?: Buffer | string; message?: string };
    return `ERROR running Klevar YOLO runtime:\n${String(err.stderr || err.stdout || err.message || error)}`;
  }
}

function splitArgs(args: string): string[] {
  return args.match(/"[^"]+"|'[^']+'|\S+/g)?.map((arg) => arg.replace(/^['"]|['"]$/g, "")) ?? [];
}

function summarizeRun(file: string): string {
  try {
    const data = JSON.parse(readFileSync(file, "utf8")) as { id?: string; role?: string; status?: string };
    return `- ${data.id ?? file}: ${data.role ?? "unknown"} ${data.status ?? "unknown"}`;
  } catch {
    return `- ${file}: unreadable`;
  }
}
