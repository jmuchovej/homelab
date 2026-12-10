# Proposal

## Why

A commit that leaves this machine is supposed to carry four properties: a committer timestamp equal to its author timestamp, an SSH signature, a clean run of the repo's hooks, and treefmt-formatted content.
Today only a human gets all four reliably, through `jj push` (aliased to `jj-hp push`) plus a manual `jj-timestamp`, and agents have to be told the sequence every time and still cannot see why a step failed.
The plugin already gives agents structured `jj_commit`/`jj_describe`/`jj_split`/`jj_squash` tools; this change extends that to publishing, so the pipeline is enforced by the tool rather than recalled by the agent, and each stage's output comes back to the agent as feedback.

## What Changes

- **New agent tools in the paseo plugin**, each usable on its own and each returning the output of the command it ran:
  - `jj_fix`: runs `jj fix` (treefmt) over the mutable commits in a revset, so formatting lands in the commit that introduced it, then runs the repo's hook runner in fix mode for whatever formatting does not cover.
    Changes the runner makes are left in the working copy and reported with their diff, never squashed automatically, so the agent places them in the right commit.
  - `jj_check`: runs the repo's hook runner in check mode over the commits being pushed, without pushing.
  - `jj_timestamp`: sets each mutable commit's committer timestamp to its author timestamp.
  - `jj_push`: the composite. It runs fix, then check, then timestamp, then pushes one named bookmark with `jj git push`, which signs through the existing `revsets.git-sign-on-push` configuration.
    It stops at the first failing stage and returns that stage's output, marked as an error.
- **Hooks run directly through prek or hk**, not through `jj-hp`.
  The plugin detects which one a repo configures and computes the commit range itself from revsets.
  Other runners (lefthook, Python pre-commit) are added when a repo needs them.
  `jj-hp` stays installed for the human `jj push` alias.
- **Hooks run in place, in the agent's paseo workspace**, which must have the bookmark being pushed checked out.
  This keeps the workspace's build state (`node_modules`, `target/`, `.venv`) available to hooks, which an ephemeral worktree would not have.
- **`jj-timestamp` becomes a supported command.**
  `modules/programs/_scripts/jj-timestamp.nu` (currently untracked WIP, not installed) is fixed to honor its `--revision` argument, to skip immutable commits and commits that already match, and to rewrite ancestors before descendants.
  It is installed through `scripts.nix` with a `jj timestamp` alias, and `jj_timestamp` calls that alias, so there is one implementation for humans and agents.
- **Formatting and hooks run in the repository's own environment** (`direnv exec <workspace root>` when an `.envrc` exists): the repo's treefmt, its formatters and configuration, the hook runner, and the tools hooks call all come from the repo's devshell, which the GUI-launched daemon does not have.
- **Push guardrails.**
  `jj_push` pushes only the bookmark the agent names (or the workspace's own bookmark), never `--all`, `--tracked`, or `--deleted`, and refuses protected bookmarks (`main` by default).
  It supports a dry run that performs every check, reports the rewrites it would make, and runs `jj git push --dry-run`.
- **Shell push spellings are denied under paseo** (`jj git push`, `jj push`, `jj-hp push`, with the existing wrapper prefixes), alongside the description-writing spellings already denied, so agents use `jj_push`.
- **Policy change:** the agent-facing instruction "Never push. I push." in `modules/ai-tools/_system-prompt.md` is replaced by: push only when the user has explicitly given permission, read that permission narrowly (the bookmarks and task it was given for, not a standing grant), and push only through `jj_push`.
  The instruction is the approval gate; no per-call harness approval is configured, because it is unverified whether harnesses can force approval on paseo-provided tools.

## Capabilities

### New Capabilities

- `agent-jj-tools`: the structured jj operations the paseo plugin gives agents in place of shell commands.
  This change specifies the publishing operations (fix, check, timestamp, push) and the shared timestamp semantics of the `jj timestamp` command.
  The existing commit tools are not respecified here; a later change can fold them in.

### Modified Capabilities

- None.

## Impact

- `modules/ai-tools/paseo/plugins/server/`: four new agent tools under `agent-tools/`, new `JJClient` methods (fix, timestamp, push, push-range resolution), a small hook-runner module (detection, fix/check argv for prek and hk), environment wrapping for subprocesses, and registration in `index.server.ts` (`attachCommitTools`).
- `modules/ai-tools/paseo/paseo.nix`: new denied prefixes.
- `modules/programs/_scripts/jj-timestamp.nu` and `modules/programs/scripts.nix`: script fix, install, and `jj timestamp` alias.
- `modules/ai-tools/_system-prompt.md`: the push instruction.
- `modules/ai-tools/AGENTS.md`: documents the tools and the pipeline order.
- Runtime dependencies: 1Password's `op-ssh-sign` for signing and `direnv` are already on the host; prek or hk come from each repo's devshell.
