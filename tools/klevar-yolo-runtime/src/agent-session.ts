import { getModel } from "@earendil-works/pi-ai";
import { AuthStorage, createAgentSession, DefaultResourceLoader, getAgentDir, ModelRegistry, SessionManager } from "@earendil-works/pi-coding-agent";
import type { ModelRoute, ThinkingLevel } from "./types.js";

export interface RunAgentOptions {
  cwd: string;
  sessionFile: string;
  prompt: string;
  route: ModelRoute;
}

export async function runAgent(options: RunAgentOptions): Promise<void> {
  const authStorage = AuthStorage.create();
  const modelRegistry = ModelRegistry.create(authStorage);
  const loader = new DefaultResourceLoader({ cwd: options.cwd, agentDir: getAgentDir() });
  await loader.reload();
  const model = resolveModel(options.route.model, modelRegistry);
  const { session } = await createAgentSession({
    cwd: options.cwd,
    model,
    thinkingLevel: (options.route.thinking ?? "high") as ThinkingLevel,
    tools: options.route.tools,
    authStorage,
    modelRegistry,
    resourceLoader: loader,
    sessionManager: SessionManager.open(options.sessionFile)
  });
  try {
    await session.prompt(options.prompt);
  } finally {
    session.dispose();
  }
}

function resolveModel(modelId: string | undefined, registry: ModelRegistry): any {
  if (!modelId) return undefined;
  const [provider, id] = modelId.includes("/") ? modelId.split("/", 2) : [undefined, modelId];
  if (provider) return registry.find(provider as never, id) ?? getModel(provider as never, id);
  return undefined;
}
