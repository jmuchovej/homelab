---
paths:
  - "modules/ai-tools/**"
---

# Authoring AI-tool config (`modules/ai-tools/`)

## Scope trap: this is `$HOME`, not this repo

These aspects build the **user's global agent config** — `~/.claude/`, `~/.gemini/`, `~/.agents/skills/` — through home-manager.
Nothing here configures agents _for the Rebellion repo_.

Repo-scoped agent instructions live in directory-level `AGENTS.md` files linked into `.agents/rules/` (this file is one of them).
If the guidance you are about to write is "when working in this repo, do X", it does not belong in this directory.

## Layout

One file per harness, each defining `rbn.programs._.ai-tools._.<harness>` with a `_.cli` sub-aspect (`lab` includes `<…/claude/cli>` alone); a desktop app the harness aspect installs is gated inline with `when-desktop`:

| File           | Aspect                         |
| -------------- | ------------------------------ |
| `claude.nix`   | `…_.claude` — Claude Code      |
| `gemini.nix`   | `…_.gemini` — Antigravity CLI  |
| `codex.nix`    | `…_.codex` — Codex CLI         |
| `ai-tools.nix` | `…_.mcp`, `…_.skills` (shared) |

`ai-tools.nix` also carries the `flake-file.inputs` declarations, the `flake.overlays.llm-agents` declaration beside its input (applied centrally by `modules/overlays.nix`), and the class-level `den.default.homeManager.imports` for `mcp-servers` — den does not honour `imports` on an aspect, so that module has to be imported at class level for its options to exist.

### Conditional MCP servers

`rbn.mcp-servers.conditional-servers.<name> = { markers, probe, command, args, env }` (declared in `ai-tools.nix` on `den.default.homeManager`, so it exists wherever `mcp-servers` does) renders a stdio server that runs `conditional-mcp.nu`.
It execs `command` when any of `markers` exists in the cwd or any ancestor, or when `probe` (a nushell expression, run in a fresh `nu` in the cwd) evaluates to `true`; otherwise it answers as an MCP server with no capabilities, so the harness lists an empty server instead of a failed connection.
Markers are checked first, so a probe costs a process only when no marker matched.
A marker may be a relative path (`src-tauri/Tauri.toml`), which also matches from inside that subdirectory because the walk reaches its parent.
The ancestor walk is unbounded, matching devenv's own root discovery, not `hooks/lib/toolchain.nu`, which stops at the repo boundary.
Use a probe when the tool itself decides eligibility: mise lists its global config in every tree, so its probe asks `mise config ls` for a config outside the global and system directories.
The gate is evaluated once, at server spawn: a marker created mid-session needs a reconnect.

### Shared agent environment

`rbn.ai-tools.env` (an `attrsOf str`, declared beside `rbn.mcp-servers` on `den.default.homeManager`, so any aspect can set it whether or not the host has a harness) is the environment every harness's shell tool should see.
The aspect that owns a tool sets its variables here (`direnv.nix` sets `DIRENV_LOG_FORMAT`), and each harness aspect renders the set into its own mechanism: Claude merges it into `settings.env`, Codex into `shell_environment_policy.set`, and Antigravity and Copilot into the `.env` files they load (`~/.gemini/.env`, `copilot/.env`).
`.env` values are written JSON-quoted, so an empty value stays a set-but-empty variable rather than depending on how each loader reads a bare `KEY=`.
OpenCode is not rendered: its config schema has no environment for the shell tool (its `env` fields belong to providers, LSPs, and MCP servers), so it would need a wrapped package or paseo's `agents.providers.opencode.env`, which lives in paseo's own, unmanaged config.
`NO_COLOR` predates the option and is still set in each harness's own block.

**`_`-prefixed paths are skipped by auto-discovery** and imported explicitly: `_lib.nix`, `_system-prompt.md`, `_claude/`.
This is the same role `.part.nix` plays elsewhere in the tree.

`_system-prompt.md` is one shared global system prompt: Claude takes it as `context`, Antigravity as `context.GEMINI`.

## The four content trees

All four are markdown walked by `import-tree` helpers in `_lib.nix`.
`initFilter` **must** be overridden in each — import-tree's default filter admits only `.nix`, and these trees are `.md`.

### `commands/<category>/<name>.md` → `load-tools`

Keyed by **basename, with nesting flattened**: `commands/git/commit-msg.md` becomes `/commit-msg`, not `/git:commit-msg`.
The category directories are for human navigation only — **basenames must be unique across the whole tree** or one silently shadows the other.

### `agents/<name>.md` → `load-tools`

Flat, same loader, same flattening.

### `skills/<name>/SKILL.md` → `load-skills`

Keys `<name>` to the **directory** holding `SKILL.md`, so the whole skill directory gets linked, not just the one file.
Local skills are merged over a pinned subset of `inputs.anthropic-skills`.

### `hooks/<name>.nu` → `mk-nu-script`

See below.
`hooks/lib/*.nu` (`mod.nu`, `tools.nu`, `toolchain.nu`, `harness.nu`, `notify.nu`) are shared nushell modules, not hooks.
A new file there needs the `!modules/ai-tools/hooks/lib/` re-include at the end of the root `.gitignore`: the Python template's unanchored `lib/` would otherwise hide it, and `jj file track` exits 0 without tracking an ignored file.

> **Loader values are paths, not file contents.**
> `programs.claude-code.{commands,agents}` is `attrsOf (either lines path)`, so handing it paths avoids one `readFile` per file at eval time.
> Keep it that way.

`output-styles/` and `rules/` hold only `.gitkeep` — scaffolding nothing reads yet.

## Hooks

`claude.nix`'s `hook-scripts` attrset is the single source of truth: one row per `hooks/<name>.nu`, giving what the script needs on `PATH` (`bins`) and which events run it (`on.<Event> = { matcher?, timeout?, condition? }`).
`condition` becomes the hook's `if` field — permission-rule syntax the harness evaluates _before_ spawning the command.
The table is then inverted into Claude's `event -> [hook]` shape.

**Adding a hook = add `hooks/<name>.nu` + one row.**
Nothing else.

`mk-nu-script` builds each script with `writers.makeScriptWriter`, using `nu-check --debug` as the build-time `check` — a parse error fails the derivation with the diagnostic rather than at hook time.
Scripts run on the nixpkgs-pinned nushell with `--no-config-file`, independent of the interactive shell's nu.

List only **external** commands in `bins`; nu built-ins already cover `mkdir`/`rm`/`date`.
Deliberate exception: `prune-comments` gets `claude` from the session `PATH` rather than `bins`, to keep the unfree package out of the wrapper closure.

`status-line` is built by the same table but is not a hook — it is wired to `settings.statusLine`.

### Toolchain enforcement

`launch-devenv` is the single enforcement point for keeping Bash commands inside a project's own toolchain; `pre-tool-use` carries the regex security checks only.

A hook is the only place this can happen.
The Bash tool spawns a fresh non-interactive shell per call, so neither devenv's `devenv hook zsh` nor direnv's shell hook ever fires, and shell state does not persist between calls.
What the tool does inherit is the session's launch environment, so a session started from an already-activated shell needs no wrapping at all — that is what the `active` check detects, and it is why the guard is silent far more often than it fires.

`toolchain detect` (`lib/toolchain.nu`) walks ancestors for `devenv.nix` first, then `flake.nix`, stopping at the enclosing repo boundary (`.jj` or `.git`, either of which may be a file rather than a directory).
Bounding the walk keeps a tree with no toolchain of its own from inheriting an unrelated parent project's.

| tree                     | wrap                       | already-active marker                    |
| ------------------------ | -------------------------- | ---------------------------------------- |
| `devenv.nix`             | `devenv shell -q -- <cmd>` | `DEVENV_ROOT`                            |
| `flake.nix` + `.envrc`   | `direnv exec . <cmd>`      | `DIRENV_DIR`, reported as `-<abs path>`  |
| `flake.nix`, no `.envrc` | `nix develop -c <cmd>`     | `IN_NIX_SHELL`, which cannot name a tree |

A flake tree without an `.envrc` falls back to `nix develop` because `direnv exec` in such a tree exits 0 and runs the command unwrapped — recommending it there would enforce nothing while costing a round trip.
Where an `.envrc` does exist, direnv is preferred because it reuses nix-direnv's cached dev shell, while `nix develop` re-evaluates and re-fetches a dirty local git input on every call.
Roots and markers are both canonicalised through `path expand`: a checkout is often reached through a symlink, and the activator always reports the resolved path.
`path expand` on an empty string yields the process cwd, so an unset marker must be special-cased or it compares equal to the detected root and silently disables the guard.

The hook denies rather than rewriting the command via `updatedInput`.
The Bash tool tracks its working directory outside the shell it spawns, so wrapping a command containing `cd` would silently lose the directory change.
A deny is self-correcting instead: Claude re-issues the command wrapped, and the real command stays visible to the user.

None of this can move into the row's `condition`.
The `if` field holds exactly one permission rule, with no negation and no cwd conditions, so the hook spawns on every Bash call and decides internally.

### Worktrees

`worktree-create` puts every worktree the harness asks for at `~/Documents/dev/worktrees/_<harness name>/<repo>--<name>` (`harness worktrees-dir` in `hooks/lib/harness.nu`), never at the in-repo `.claude/worktrees/<name>` Claude proposes.
Outside the checkout is mandatory for colocated jj repos: a jj workspace has no `.git`, so inside a git checkout Claude's git discovery resolves to the main checkout and it refuses the path as an isolation worktree.
`<repo>` is the checkout's basename with no disambiguating hash: every repo has exactly one canonical tree (a fork is checked out once, with the fork as `origin` and the source as `upstream`).
`<name>` is the slug Claude keeps unique per worktree — user-given, generated, or `bridge-cse_<cloud session>`.
`session_id` would not do: every `isolation: worktree` subagent of one session shares it, and a fresh `--worktree <name>` launch must reopen the same directory.
`worktree-rename` reads the slug back from the segment after `--`.

`mk-notifier` bakes one harness's identity into `hooks/notify.nu` as flags, so callers pass just a message.
Icons come from `assets/<harness>{,-dark,-light}.png`, picked by system appearance at runtime; `sender` is a macOS bundle id that makes Notification Center show that app's icon.

## Paseo plugin (`paseo/`)

A pnpm workspace holding one Paseo plugin, `rbn-paseo-plugins` in `plugins/`, installed into the daemon by directory path (`paseo plugin install <absolute path to plugins/>`, then `paseo plugin reload rbn-paseo-plugins` after edits).
One plugin with separately registered parts, not one plugin per feature: `plugins/server/hooks/<feature>/<verb>-<noun>.ts` holds one hook handler each, `plugins/server/agent-tools/<tool>.ts` one agent tool each, their `index.ts` barrels re-export, and `index.server.ts` is the single record of which hook runs where.
App-side parts follow the same shape under `plugins/client/<feature>/`: the feature's `index.ts` builds its finished contribution objects (`shellCommandTransformer`, `shellCommandRenderer`), and `index.client.tsx` only registers them.
Both entries stay pure registration lists so each `contribute` reads as the plugin's requirements of paseo's plugin system, while everything that belongs to one feature's namespace (ids, kinds, schemas, handlers) stays local to that feature.
Every module other than the two entries must sit under `client/`, `server/`, or `shared/`, or the daemon's compile fails.
Shared helpers live in `plugins/server/utils/` (`jj`, `paths`, `slugify`, `getHarnessModel`); prefer importing them over re-declaring a local copy.
`paths.ts` owns `WORKTREES_ROOT`; it must not come from a shell variable, because the daemon runs with the desktop app's environment and `workspace.isManaged()` gates every destructive step on it.
`createJJClient(cwd, { config })` returns a `JJClient` whose only state is the directory and optional `--config` keys applied to every command (the Assisted-by trailer rides on that).
Call sites use intent-named methods, never command strings: `commit`, `describe`, `root` (the main checkout), `log.{resolve,summary}`, `workspace.{is,isManaged,name,root,add,rename,forget,align}`, `bookmark.{create,list,rename,delete,advance}`, `git.{revParse,attach}`.
Each namespace is also callable as a raw tag with its subcommand as prefix (`` repo.workspace`list` ``), built with the `callable` helper (`defineProperty`, because a function's own `name` is read-only and `Object.assign` throws at plugin load); `` repo.run`…` ``, `` repo.read`…` `` (adds `--ignore-working-copy`) and `` repo.try`…` `` are the unprefixed forms.
Add a method for a new need rather than reaching for any of the tags; they exist as escape hatches and should stay rare.
`bookmark.create` and `bookmark.rename` return `false` instead of throwing when the bookmark already exists or is missing, which is the only "try" semantics the hooks need.
The tag follows execa's own contract because it is built on `parseCommandString`, which splits on spaces and knows no quoting: literal text splits, each `${}` stays one argument, an array spreads, so anything with spaces or quotes (a revset, a template) must be interpolated, never written inline.
Paths go through `pathe`, names through `scule`, processes through `execa` (with `reject: false` and `result.failed`), and filesystem checks and mutations through `fs-extra/esm` (`pathExists`, `copy`, `ensureDir`, `remove`, `readJson`), never `node:path`, hand-rolled case code, `child_process`, or a local `exists`.
`fs-extra/esm` exports only fs-extra's own methods, so a plain `readFile` stays on `node:fs/promises`.
execa's dependency chain logs one `fs.F_OK is deprecated` warning to the plugin's stderr at load; it is noise, not a fault.
The daemon compiles the TypeScript itself with esbuild and bundles runtime dependencies from `node_modules`, resolving pnpm's global virtual store as a linked dependency root; versions are pinned in the `catalog:` of `pnpm-workspace.yaml`.
Paseo supplies `@getpaseo/plugin`, zod, `react`, and `react-native` at runtime (the last two are dev dependencies for typechecking only); the SDK pins must track the installed daemon (`paseo --version`).
The `addHook` API with `workspace.create.before` / `workspace.create.after` / `workspace.archive.after` names is on paseo's main (#8081) but not in the released 0.14.0, whose SDK still has only `before` / `on`; the entry file carries a `STAGED` marker for the switch.
pnpm 12 refuses packages younger than its minimum release age and writes a `minimumReleaseAgeExclude` list into `pnpm-workspace.yaml` when told to proceed; expect to extend it on every bump.
No Node runtime is on PATH here (the nix `pnpm` is a standalone binary), so typecheck with bun from inside a package: `bun ./node_modules/typescript/bin/tsc --noEmit`.
Tests import `bun:test`, so `tsconfig.json` excludes `*.test.ts`; run them with `bun test client/`.

### `hooks/jj`

Paseo only knows `git worktree add`, and a git worktree carved from a colocated jj checkout has no `.jj`: agents in it cannot use jj, and `jj git init` there makes an unrelated repo that never links back to the default workspace.
The plugin intercepts `workspace.create` requests of kind `worktree`, runs `jj workspace add --colocate` itself, and returns the result as a `directory` source.
Paseo then classifies it as a `worktree` workspace (it has a main repo root) that paseo does not own.
A colocated secondary workspace is a real git worktree, so paseo's diff-against-base review works unchanged: HEAD sits at the parent of `@`, and `@`'s content shows as uncommitted changes.
Placement is `~/Documents/dev/worktrees/_paseo/<repo>/<slug>` (the Claude hook uses `_claude/<repo>--<name>`), and `devenv.local.nix` is copied over for the same reason it is there.
The slug is the request `title` when one is given (only the CLI's `--title` sends one; the app names workspaces after creation, from the first prompt), then the branch name, then paseo's generated slug, kebab-cased with scule's `splitByCase` (with a space separator added) and non-alphanumerics scrubbed so the result is a valid bookmark name.
A bookmark named after the slug is created on the base (`@-`) at creation and `align()` runs at once, so git's HEAD names the workspace before any commit exists; native paseo creates a git branch at the same point.
The bookmark is only a ref on an existing commit, so it adds nothing to history, and it is plugin-owned: it always sits at or below `@-`.
`workspace.align()` pulls a bookmark found on `@` back to `@-` (workspaces created before this rule), moves it forward to jj-hooks' `bookmark-advance-to` revset bounded at `::@-` (not `::@`: describing a non-empty `@` would otherwise move it onto `@` and lose the name until the next commit), then attaches git's HEAD to the branch with `git symbolic-ref` when the branch and `@-` are the same commit.
jj writes a detached HEAD at `@-` whenever `@-` moves (`commit`, `new`, `squash` into the parent, rebase), and also whenever jj itself moves or renames the bookmark HEAD points at, so alignment runs after every agent tool, after rename sync, and on `agent.turn_ended` as the catch-all for shell commits.
Never attach HEAD by hand to a branch that is not on `@-`: jj treats a HEAD it did not write as a checkout, makes that commit the new `@-`, and stacks a fresh empty `@` on it (recover with `jj edit <the original @>`).
An attached HEAD is what gives git, Zed, and paseo a branch name instead of `HEAD`; the directory name stays whatever it was created as, and the jj workspace name and bookmark are the identifiers that follow renames.
When paseo renames the workspace (first-prompt auto-naming or `paseo workspace rename`), the plugin renames the bookmark and the jj workspace to the slugified name, mirroring paseo's own branch rename; it learns about renames through `paseo.workspaces.subscribe`, which only fires while a `workspaces.list({ subscribe: {} })` is alive, so one is held for the plugin's lifetime.
The base revision is translated from paseo's git spelling: the app's picker sends `refs/heads/<name>` (jj: `<name>@git`, then the local bookmark) or `refs/remotes/<remote>/<name>` (jj: `<name>@<remote>`), the CLI's `--base` sends what it was given (`origin/main` becomes `main@origin`, `main` stays), and no ref at all means `main@origin`, then `main`, then jj's `@-`.
`paseo.json` `worktree.setup` is re-implemented in `setup-jj-workspace.ts` (same file, same `bash -c`, same `PASEO_*` variables except `PASEO_WORKTREE_PORT`), because paseo only runs its own `runWorktreeSetupInBackground` from the git-worktree flow and the `workspace.setup.run` request starts setup only when it clears an `untrustedSource` block.
Output goes to `paseo plugin logs rbn-paseo-plugins`, not to the app's setup panel, and setup output that is not gitignored lands in `@`.
On `workspace.archived` for a path under that root, the plugin deletes the bookmark if it adds no commit of its own (it sits on an empty change, or on a commit `trunk()` or another bookmark already reaches, matched with `bookmarks(~exact:"<name>")`), then runs `jj workspace forget` and removes the directory, because paseo never deletes a directory it does not own.

Consequences that are not visible in the code:

- `paseo.json` `worktree.teardown` and `worktree.terminals` are paseo's: teardown still runs from the archive service, terminals are not started at all.
- Change-request and PR checkouts fall through to paseo's git path untouched.
- Agents must use jj inside the workspace.
  A `git commit` there makes jj reset `@` onto the new HEAD and leaves the old working-copy commit behind as a stray.
- The daemon is spawned by the desktop app with a GUI PATH, so `jj` and `git` are resolved from the nix profile paths listed in `server/utils/jj.ts`.
  Never call `os.userInfo()` there: the plugin process cannot always read the passwd database, and a throw at module load takes the whole plugin down (it did, on 2026-11-01); the username comes from `$USER` or the home directory's basename.
- Bare-string revset patterns such as `description("x")` match the whole string, not a substring; use `description(substring:"x")` when probing in tests.
- The CLI sends only `cwd` while the app sends a `projectId`; the plugin resolves the project by root path so CLI-created workspaces nest under the checkout's project when one is registered.

### `agent-tools`

Paseo knows which harness and model an agent runs, so the `Assisted-by` trailer no longer needs a per-harness shell hook: `agent.session_open` attaches four agent tools, `jj_commit`, `jj_describe`, `jj_split`, and `jj_squash`, to every interactive agent whose cwd is a jj checkout.
Each tool runs through `createAttributedJJClient`, whose `--config rbn.assisted-by.{tool,model}` makes the existing `commit_trailers` template render the trailer; the harness label comes from the providers snapshot and the model label from the provider's model list, with the raw id as fallback.
Early in a session the agent record may still hold the creation alias (`haiku`), which the model list does not carry, so the lookup also matches the alias against model ids, newest first.
The tools are structured inputs only, at fileset granularity: `jj_commit` takes `message` and optional `paths`, `jj_describe` takes `message` and `revision`, `jj_split` takes `revision`, `paths`, and the first half's `message`, and `jj_squash` takes `from`, `into`, optional `paths`, and exactly one of `message` or `keepDestinationMessage`.
That last rule exists because a squash with neither makes jj open an editor, which the daemon cannot drive; `--parallel` splits are left out because the remainder would no longer be reachable as `children(<change>)`.
Split and squash rewrite commits, so both pin the target's change id first and read results back by it: a split keeps the change id on the selected half and makes the remainder its child, and a squash keeps the destination's.

The shell spellings are denied by the paseo aspect (`rbn.programs._.ai-tools._.paseo` in `ai-tools.nix`), in each harness paseo runs and in that harness's own syntax: Claude `permissions.deny`, a Codex `jj-tools.rules` file of `prefix_rule(decision = "forbidden")`, OpenCode `permission.bash` globs, and Antigravity `command(...)` entries.
One list, `jj-describing` plus `jj new` with `-m` or `--message`, each bare and behind `direnv exec . `, is rendered into all four; `jj new` without a message writes no description and stays allowed.
These are harness-global, not paseo-session-scoped: with the paseo aspect on, a plain `claude` or `codex` session outside paseo cannot write a jj description from the shell either, by design.
The Claude `assisted-by` hook still denies the same commands when `PASEO_AGENT_ID` is set, with a message naming the tools, and its trailer rewrite now only matters on hosts without the paseo aspect.
Verified: the generated Codex rules pass `codex execpolicy check` (forbidden for the listed commands, no match for `jj new`, `jj log`); OpenCode documents last-match-wins and that `deny` holds under `--auto`, so a later broader `bash` rule must not be added after these.
Unverified: Antigravity's `command(...)` matching has no local checker, and whether its `--dangerously-skip-permissions` (paseo's "full-access" mode) still honours a deny is undocumented.
A plugin could also deny by answering `agent.permission_requested` with `respondToPermission`, but that only fires when the harness asks, so it is a fallback for harnesses without a deny mechanism, not the primary gate.

Testing plugins from inside an agent session: this Claude Code session is itself a paseo agent (`PASEO_AGENT_ID` is set), and `paseo run` then scopes to the caller's workspace and ignores `--cwd`.
Always register the target directory as a workspace and pass `--workspace <id>`, or the test agent runs in the homelab checkout.
Claude's bypass mode id is `bypassPermissions`, not `bypass`.

### `client/shell`

Every shell tool call, from every harness paseo runs, is redrawn by a client timeline transformer instead of paseo's own row.
Paseo's row summarises a call as the raw command on one line and expands into a horizontal `ScrollView`, so a command wrapped the way `launch-devenv` demands (`SECRETSPEC_REASON="…" devenv shell -q -- sh -c '…'`) shows only its wrapper, and reading the rest means scrolling sideways, worst on mobile.
`parse.ts` takes the command apart for display only: leading assignments, with `SECRETSPEC_REASON` kept as the row's "why"; a chain of activators (`secretspec run … --`, whose `--reason` also counts, `devenv shell … [--]`, `direnv exec <dir>`, `nix develop … -c`); one `sh -c` script; and the exact `2>&1 | grep -v "Running devenv"` banner filter.
It then puts each top-level statement on its own line, keeping `&&`/`||` at line ends so every line is still valid shell, and leaves heredocs and unbalanced quotes on their original lines.
The parser must never hide text: anything after an unwrapped script is shown as "outside the wrapper", the banner filter is dropped only when it is the whole remainder, an unterminated quote falls back to the raw command, and the expanded row repeats the raw command verbatim.
Permission prompts are a separate surface and still show the raw command.
Output and error text pass through `ansi.ts`, because paseo strips ANSI escapes only from its terminals and worktree-setup logs, never from tool output, and the escape byte is invisible while the rest of each sequence (`[0m`, `[31m`) is not.

Consequences that are not visible in the code:

- A transformer can only return plugin rows, and Overview groups only native tool calls and thoughts, so in Overview each shell call stands alone and splits the "ran N commands" group around it.
  Detailed mode is unaffected.
- The SDK exports no shell-row component, so status, output, exit code, and errors are re-implemented in `row.tsx`.
- A client entry makes each connected app check `requirements.paseo` before evaluating it.
- Chat find matches a replacement row only when the query also matches the original tool call.

## Skills materialization is two hops

Every skill first lands in `~/.agents/skills/<name>`.
How it is linked onward turns on one question: **does the harness write into its own skills directory?**

- **Writers get per-skill links** — one `mkOutOfStoreSymlink` per skill, so the directory itself stays real and writable.
  Claude (home-manager installs plugin skills into `~/.claude/skills/`) and Codex (built-ins in `.system/`, `$skill-installer` drops fetched skills alongside) both qualify.
  A whole-root link here would send their writes into the shared `.agents/skills` root and leak them into every other harness.
- **Readers get a whole-root link** — Antigravity, at `~/.gemini/antigravity-cli/skills`.
  Not `programs.antigravity-cli.skills`: that option copies its source into the store and so cannot point at `$HOME`.

Do not declare anything else under `.gemini/antigravity-cli/skills`: recent home-manager renders `programs.antigravity-cli.commands` as skills inside that same directory.

## Permissions

`_claude/permissions.nix` returns three profiles — `conservative`, `standard`, `autonomous` — each `{ allow, ask, deny }` of Claude rule strings, built up by layering (`allow.standard` extends `allow.conservative`).
The matching `conservative` / `standard` / `autonomous` sub-aspects in `claude.nix` select one and set `defaultMode` to match.
