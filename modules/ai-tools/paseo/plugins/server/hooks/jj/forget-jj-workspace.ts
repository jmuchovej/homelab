import type { PluginHookContext, PluginHookWorkspace } from "@getpaseo/plugin/server";
import { remove } from "fs-extra/esm";
import { resolve } from "pathe";

import { createJJClient, useLogger } from "../../utils";

const log = useLogger("jj-hooks::forget");

export async function forgetWorkspace(
  { workspace }: { workspace: PluginHookWorkspace },
  context: PluginHookContext,
): Promise<void> {
  const repo = createJJClient(workspace.cwd);
  if (!repo.workspace.isManaged() || !(await repo.workspace.is())) return;

  const { entries } = await context.paseo.workspaces.list();
  const shared = entries.some(
    (other) =>
      other.id !== workspace.id &&
      other.workspaceDirectory !== undefined &&
      resolve(other.workspaceDirectory) === repo.cwd,
  );
  if (shared) {
    console.log(`jj-workspaces: ${repo.cwd} still backs another workspace; keeping it`);
    return;
  }

  // A leftover: on an empty change, or on a commit trunk or another bookmark
  // already reaches, so deleting it loses no commit.
  const name = await repo.workspace.name();
  const unused = await repo.log.resolve(
    `bookmarks(exact:"${name}") & (empty() | ::trunk() | ::bookmarks(~exact:"${name}"))`,
  );
  if (unused) {
    await repo.bookmark.delete(name);
    log.info(`deleted unused bookmark ${name}`);
  }

  await repo.workspace.forget();
  await remove(repo.cwd);
  log.info(`forgot and removed ${repo.cwd}`);
}
