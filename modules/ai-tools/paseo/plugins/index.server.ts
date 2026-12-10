import type {
  PluginHookContext,
  PluginServerContext,
  PluginSessionOpenRequest,
} from "@getpaseo/plugin/server";

import { jjCommit, jjDescribe, jjSplit, jjSquash } from "./server/agent-tools";
import { alignWorkspace, createWorkspace, forgetWorkspace, setupWorkspace } from "./server/hooks";
import { createJJClient } from "./server/utils";

export default function contribute(server: PluginServerContext) {
  const disposers = [
    server.addHook("workspace.create.before", createWorkspace),
    server.addHook("workspace.create.after", setupWorkspace),
    server.addHook("workspace.archive.after", forgetWorkspace),
    server.addHook("agent.open.before", attachCommitTools),
    server.addHook("agent.turn.after", alignWorkspace),
  ];
  return () => {
    for (const dispose of disposers) dispose();
  };
}

// Agents in a jj checkout get structured commit tools, so shell `jj commit`
// and `jj describe` can sit behind a deny or ask permission rule instead.
async function attachCommitTools(
  { request }: { request: PluginSessionOpenRequest },
  _context: PluginHookContext,
): Promise<PluginSessionOpenRequest | undefined> {
  if (request.purpose !== "interactive") return;
  const jj = createJJClient(request.cwd);
  if (!(await jj.workspace.root())) return;

  return {
    ...request,
    tools: [...request.tools, jjCommit, jjDescribe, jjSplit, jjSquash],
  };
}
