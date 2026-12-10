# Tasks

## 1. Preconditions

- [ ] 1.1 Confirm `jj git push` signs with the current config: push a throwaway bookmark to a scratch remote (a local bare repo) and verify `git log --show-signature` on the pushed commit shows a good signature.
- [ ] 1.2 Confirm `direnv exec <root> pwd`, run from a different directory, prints that directory rather than `<root>`; verify by running it from a paseo workspace subdirectory.
- [ ] 1.3 Confirm the runner commands behave as the design's table assumes: in a scratch workspace of this repo, `prek run --hook-stage pre-commit --from-ref F --to-ref T` runs all three hooks over the range; in a waypoints workspace, `hk check --from-ref F --to-ref T` modifies nothing and `hk fix` does, and find the hk flag that runs over all files without ref bounds.

## 2. `jj timestamp` command

- [ ] 2.1 Fix `modules/programs/_scripts/jj-timestamp.nu`: honor `--revision` (default `::@- & mutable()`), intersect with `mutable()`, skip commits whose timestamps already match, process ancestors first, drop the unused `$changes` binding; verify with `nu-check`.
- [ ] 2.2 Install it from `modules/programs/scripts.nix` and add `aliases.timestamp = argv "util exec -- jj-timestamp"`; verify the da-n1x home path build contains `bin/jj-timestamp` and `jj config get aliases.timestamp` resolves after switch.
- [ ] 2.3 In a scratch repo, create a two-commit stack with backdated authors (`JJ_TIMESTAMP=… jj new`), run `jj timestamp`, and verify both commits have committer == author, an immutable commit is untouched, and a second run rewrites nothing.

## 3. `JJClient` and runner support

- [ ] 3.1 Add an environment wrapper to `server/utils/jj.ts` that runs a command as `direnv exec <workspace root> …` when `<root>/.envrc` exists, resolving `direnv` through `getBinaryFor`; verify `bun ./node_modules/typescript/bin/tsc --noEmit` passes.
- [ ] 3.2 Add range resolution for a bookmark and remote (`T`, the `F` list, the push set `F::T & mutable()` minus `F`, and the all-files fallback); verify against `jj log -r` in a scratch workspace for a tracked bookmark, an untracked new bookmark, and a remote with no shared history.
- [ ] 3.3 Add a check that the working copy's content equals a bookmark's tip (`jj diff --from X --to @` empty); verify it passes right after `jj_commit` and fails with uncommitted edits.
- [ ] 3.4 Add `server/utils/hook-runner.ts`: detection per the spec (including the ambiguous and none cases) and fix/check argv builders for hk and prek; verify typecheck and that detection picks hk for a waypoints workspace and prek for this repo.
- [ ] 3.5 Add `fix(revset)`, `timestamp(revset, {dryRun})`, and `push({bookmark, remote, dryRun})` methods that capture stdout/stderr and exit code instead of throwing; verify typecheck passes.

## 4. Agent tools

- [ ] 4.1 Add `server/agent-tools/jj-fix.ts`: `jj fix` over the revset, then the runner's fix mode in place, returning rewritten commits and, if the runner changed files, the working-copy diff as an error result; verify in a paseo test workspace (`--workspace <id>`, never `--cwd`) that an unformatted file is fixed in its own commit and a deadnix-style fix is left in `@`.
- [ ] 4.2 Add `server/agent-tools/jj-check.ts` and `jj-timestamp.ts` with zod schemas (bookmark/revset optional; `stage` on check), returning the command output and `isError` on failure; verify each in a test workspace, including the refusal when the bookmark is not checked out.
- [ ] 4.3 Add `server/agent-tools/jj-push.ts`: resolve one bookmark (default: workspace bookmark), refuse protected bookmarks, run fix → check → timestamp → push, stop at the first failure, return a per-stage report; verify the runner-fix-stops, hook-failure, protected-bookmark, and dry-run scenarios from the spec in a test workspace against a local bare remote.
- [ ] 4.4 Register the four tools in `attachCommitTools` in `index.server.ts`; verify `mcp__paseo__jj_push` and the others appear for a new agent in a jj workspace.
- [ ] 4.5 Document the tools, stage order, runner table, in-place precondition, and protected list in `modules/ai-tools/AGENTS.md` (one sentence per line); verify the section reads correctly against the implementation.

## 5. Harness wiring

- [ ] 5.1 Add push spellings (`jj git push`, `jj push`, `jj-hp push` × wrappers) to the denied prefixes in `modules/ai-tools/paseo/paseo.nix`; verify with `codex execpolicy check --rules` and by evaluating the rendered Claude and opencode settings.
- [ ] 5.2 Replace "Never push. I push." in `modules/ai-tools/_system-prompt.md` with: push only with the user's explicit permission, interpret that permission narrowly (the bookmarks and task it was given for, never a standing grant), and push only through `jj_push`; verify the rendered global instructions after switch.

## 6. Integration

- [ ] 6.1 After `nh darwin switch` and a Paseo relaunch, have an agent in a test workspace of each repo kind (prek: this repo; hk: waypoints) commit an unformatted change and call `jj_push` to a local bare remote; verify the pushed commit is formatted, signed, and has committer == author, and that a shell `jj git push` from the same agent is denied.

## Workflow follow-up

- Archive the change once the tools have been used for a real push.
