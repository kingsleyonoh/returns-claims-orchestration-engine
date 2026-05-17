# Klevar YOLO Runtime on Pi

The Klevar YOLO Runtime is the Pi SDK execution layer for template YOLO mode. It keeps the existing markdown prompts as policy/source material, but moves orchestration and verification into code.

## Easiest Usage

### Inside Pi

```text
/yolo-dry
/klevar-yolo dry-run next 1
/klevar-yolo next 1
/klevar-yolo phase 1
/yolo-replay batch-001-implement
/yolo-status
```

The Pi extension auto-installs runtime dependencies with `npm ci` and builds the runtime if `dist/cli.js` is missing.

### PowerShell

```powershell
.\scripts\klevar-yolo.ps1 dry-run next 1
.\scripts\klevar-yolo.ps1 next 1
.\scripts\klevar-yolo.ps1 phase 1
```

### Bash / Git Bash / WSL

```bash
bash scripts/klevar-yolo.sh dry-run next 1
bash scripts/klevar-yolo.sh next 1
bash scripts/klevar-yolo.sh phase 1
```

The wrapper scripts auto-run `npm ci` and `npm run build` on first use.

## Direct Runtime Command

```bash
cd tools/klevar-yolo-runtime
npm ci
npm run build
cd ../..
node tools/klevar-yolo-runtime/dist/cli.js dry-run next 1
node tools/klevar-yolo-runtime/dist/cli.js next 1
node tools/klevar-yolo-runtime/dist/cli.js replay batch-001-implement
```

## Guarantees

The runtime is designed to enforce:

1. Fresh Pi `AgentSession` per sub-agent.
2. No master conversation carry-over into sub-agents.
3. Worktree isolation for writable implementation batches.
4. Dual output: human markdown + machine JSON.
5. Runtime-owned validation for result contract, TDD, E2E, wiring, path policy, secrets, command re-runs for GREEN/REGRESSION/E2E evidence, active project-local checks, business-logic evidence, and duplicate artifact detection.
6. Separate validation sub-agent after machine gates, with validator JSON verdict enforcement.
7. Dedicated audit dispatch for `[AUDIT]` batches and journal sub-agent dispatch for build-journal/gate evidence.
8. Runtime-owned commits, progress ticking, closeout gates, and inbox reconciliation.
9. Failure-pattern tracking in `.yolo/failure-patterns.json` with reinforcement dispatch after the configured recurrence threshold.
10. Replayable prompts, manifests, sessions, and journal entries under `.yolo/`.

## Public Release Posture

`tools/klevar-yolo-runtime/`, `.pi/`, wrapper scripts, and this documentation are intended to remain with projects that want public Pi runtime support. Runtime audit state under `.yolo/` is tracked during development but stripped by `/prepare-public`; if `.yolo/runtime.config.json` is removed during public prep, the runtime recreates default config on first run.

## Runtime Files

| Path | Purpose |
|------|---------|
| `.yolo/runtime.config.json` | Model routing, gate policy, path policy |
| `.yolo/pi-sessions/` | One Pi session per master/sub-agent run |
| `.yolo/subagent-prompts/` | Exact materialized prompts for replay |
| `.yolo/subagent-runs/` | JSON manifests for every sub-agent invocation |
| `.yolo/batch-results/` | Human + JSON batch outputs |
| `.yolo/worktrees/` | Isolated implementation worktrees |
| `.yolo/journal.md` | Runtime journal |
| `.yolo/gates/` | Runtime and sub-agent proof-on-disk gates |
| `.yolo/failure-patterns.json` | Recurring failure signatures and reinforcement state |

## Wired-or-Fail

Entrypoint work (`[API]`, `[UI]`, `[JOB]`, `[INTEGRATION]`) must prove reachability. A handler, component, job, or command existing on disk is not enough. Result JSON must include `wiring.entrypoints[]` with `verifiedBy` evidence.

If no reachable path exists, the result must fail with:

```json
{
  "status": "FAILURE",
  "failureType": "UNWIRED_CODE"
}
```

## Hardened Honesty Gates

The runtime now ports the load-bearing YOLO safeguards into code:

- Active `.agent/knowledge/checks/*.md` files are injected into sub-agent context; result JSON must report how many checks were evaluated and whether any triggered.
- Repeated failure signatures are recorded in `.yolo/failure-patterns.json`; after `reinforcementThreshold` recurrences, the runtime dispatches `yolo-subagent-reinforce.md`.
- Runtime gate files are written under `.yolo/gates/` for machine gates, E2E, journal, and closeout; the next batch refuses to start if the previous batch is missing core gates.
- `[AUDIT]` progress items dispatch `yolo-subagent-audit-coverage.md` instead of the implementation agent.
- Journal closeout dispatches `yolo-subagent-journal.md` and writes a journal gate.
- `docs/yolo-inbox.md` pending entries are included in context and entries listed in `inbox.handledTitles` are moved to Handled after a successful batch.
- Generated artifacts listed in result JSON are checked for duplicate content to catch placeholder-stuffing.
- Business-bearing batches must include `businessLogic` evidence tying the behavior to a source-of-truth rule, observable paths, and a proving test.
