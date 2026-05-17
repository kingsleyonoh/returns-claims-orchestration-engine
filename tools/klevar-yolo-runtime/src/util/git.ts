import { execCommand } from "./process.js";

export async function git(cwd: string, args: string): Promise<string> {
  const result = await execCommand(`git ${args}`, cwd, 120000);
  if (result.exitCode !== 0) throw new Error(result.stderr || result.stdout || `git ${args} failed`);
  return result.stdout.trim();
}

export async function gitStatus(cwd: string): Promise<string[]> {
  const output = await git(cwd, "status --short");
  return output ? output.split(/\r?\n/) : [];
}

export async function gitDiffNames(cwd: string): Promise<string[]> {
  const output = await git(cwd, "diff --name-only");
  return output ? output.split(/\r?\n/) : [];
}

export async function nextBatchNumber(cwd: string): Promise<number> {
  const result = await execCommand("find .yolo/batch-results -type f -name 'batch-*-*.json' 2>/dev/null | sed -E 's/.*batch-([0-9]+)-.*/\\1/' | sort -n | tail -1", cwd, 30000);
  const last = Number(result.stdout.trim());
  return Number.isFinite(last) && last > 0 ? last + 1 : 1;
}

export async function createCommit(cwd: string, message: string): Promise<string> {
  await git(cwd, "add .");
  await git(cwd, `commit -m ${JSON.stringify(message)}`);
  return git(cwd, "rev-parse --short HEAD");
}
