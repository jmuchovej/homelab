---
paths:
  - "modules/programs/**"
---

# programs/ — application & tool configs

One aspect per program: `rbn.programs._.<category>._.<name>`, referenced as `<rbn/programs/<category>/<name>>`.
An aspect may legitimately carry **both** system-level (`os`/`nixos`/`darwin`) and user-level (`homeManager`) keys — scope is a per-program decision, not a rule that programs are HM-only.

## Scope: user vs system

Ideal default is **user scope** (`homeManager`): a program that follows the user works on hosts where they have no root (HPC clusters and other managed systems) — HM is the only layer guaranteed everywhere.
From there, add system scope when the criteria say so:

- **System-wide default**: the tool should replace a built-in for every user, root, and scripts (eza, rg, fd over their ancient system counterparts) → install at `os` level too.
- **Root access**: if the fleets this program targets include hosts where system-level install is impossible, the user-scoped half must be able to stand alone — don't hide required config behind the system half.
- **Homebrew-only on macOS**: Homebrew installs are system-level by nature.
  darwin homebrew contributions (`casks`/`brews`/`masApps`) are declared unconditionally — they are inert unless the `<rbn/system/homebrew>` aspect is present (nix-darwin's `homebrew.enable`, which that aspect sets, gates realization; the options themselves do nothing when it's absent).
  When a program can only come from Homebrew there, its NixOS counterpart typically also installs at the system level, keeping the aspect symmetric across platforms.

The layering (system-wide install/default + user-level configuration or override) is **deliberate and lives in the one owning aspect**.
The anti-pattern is _accidental_ duplication: two different aspects installing or configuring the same tool, or the same tool arriving via both Homebrew and nixpkgs on one host — that's PATH shadowing and activation conflicts.

## Taxonomy (the method)

Categories are directories; a flat `<category>.nix` file is a category whose members are too small to split (e.g. `social.nix`, `media.nix`, `creative.nix`).
Current categories: `browsers/`, `desktop/`, `development/` (language toolchains), `documents/`, `editors/`, `emulators/` (terminal emulators), `security/`, `terminal/` (CLI tools), `toolchains/`, `vcs/`, plus `baseline.nix` (universal CLI floor) and `databases.nix`.

- **Editors are their own category**, deliberately not under `development/`.
- A program joins a _suite_ (`suites/common.nix`) or a _user's_ includes — programs never include each other except through genuine dependency.

## Conventions

- **One aspect owns each program and each dotfile.**
  Others extend through that aspect's options, never by writing the same file.
- **Dock identity lives here; dock placement does not.**
  A GUI program aspect declares `dock.key` — its bundle name without `.app`, spelled exactly as the installer writes it (`"Brave Browser"`, `"zoom.us"`, `"superwhisper"`; check the cask's `app "…"` line or the package's `Applications/` dir, not the marketing name) — and `dock.source`, how it lands on disk: `hm`, `brew`, `user-apps`, `root-apps`, `nix-apps`, or `system-apps`.
  `dock.path` overrides both for anything off that map.
  `dock` is a den reserved key (`system/dock` registers it), so it is plain data merged last-definition-wins: set it once, in the program's own file, and never from a user file — a second definition replaces the whole attrset, dropping `key`.
  `dock` sits on the program's outer aspect, never inside its `when-desktop` gate: content a policy injects is missing from `user.aspects` when the program reaches the user through `provides.<host>`, so a gated `dock.key` throws in the dock builder.
  Outside the gate it is inert data on hosts that render no dock.
  `dock.source` names where the app is **launched from**, which is not always where the aspect installs it: an app that relocates itself into `/Applications` on first launch (1Password does, and refuses to run anywhere else) is `root-apps` however it was installed.
  Which group an app sits in, and in what order, is the user's call — see `users/AGENTS.md`.
- **1Password installs once, through the system modules.**
  `_.onepassword._.system` enables `programs._1password-gui` with the beta package (nixpkgs' module on NixOS, nix-darwin's on macOS), and only the host-side `desktop` suite includes it.
  On macOS that module rsyncs the bundle into `/Applications/1Password.app`, the only path 1Password runs from; home-manager can only install under `$HOME`, and any other copy is one 1Password relocates itself out of.
  On NixOS the module adds what a bare `systemPackages` install lacks: the setgid `1Password-BrowserSupport` wrapper for the browser extension, and `polkitPolicyOwners` for system-auth unlock.
  The system half is its own sub-aspect because `suite/common`, which users include, also carries `onepassword`: `programs._1password-gui.package` accepts one definition, and a desktop host would otherwise get it from both its own tree and the user's.
  Home-manager keeps only `gpg.ssh.program`, the `op-ssh-sign` of the running app: `/Applications/1Password.app` on macOS, the beta package's `bin/` on Linux.
  Where the gate is off (servers, standalone HPC homes) it stays unset and `_.cli` falls back to `ssh-keygen`, which signs through a forwarded agent.
- Per-user identity (git user.name etc.) currently lives inline in program aspects — acceptable while there's effectively one human user; revisit if that changes.
- **Zed's settings, keymap, and tasks are data files** (`editors/zed-{settings,keybinds,tasks}.json`), read by `lib.importJSON` in `editors/zed.nix`.
  They must stay strict JSON — no comments, no trailing commas — because `builtins.fromJSON` rejects both; `.zed/settings.json` maps them to Zed's schemas as JSON (not JSONC) so the editor flags either.
  `zed.nix` owns only the font keys; repeating one in the JSON fails the merge.
  Per-language `languages`/`lsp`/`file_types` entries stay in their `development/` aspects.
  `load_direnv = "shell_hook"` and `terminal.detect_venv = "off"` go together: direnv (running devenv) supplies the environment and the devshell LSPs, so Zed must not activate venvs itself.
- **Agent shells get direnv's and devenv's warnings and errors, not their status chatter.**
  `terminal/direnv.nix` adds `DIRENV_LOG_FORMAT = ""` to `rbn.ai-tools.env`, which silences direnv's status lines (`loading`, `export`, `using flake`) for agents only; direnv's own errors and its "taking a while" warning go through its error logger, which ignores the format.
  nix-direnv sends its warnings through `log_status` as well, including the fallback to the previous environment after a failed devShell evaluation, so `programs.direnv.stdlib` (written to `direnvrc`, which direnv sources after `lib/*.sh`) redefines `_nix_direnv_warning` to log through `log_error` whenever the format is set but empty.
  The override keys on the empty format, not on agents, so interactive shells keep every line.
  devenv needs nothing: it detects coding agents itself (`is_ai_agent`, which `DEVENV_NO_AI_AGENT` disables) and drops to warn level, which makes an agent's `devenv shell -q` redundant.
- **Repo-authored scripts are not aspects.**
  Each is `_scripts/<name>.nu`, installed as `<name>` by `scripts.nix` (`<rbn/programs/scripts>`) through `lib.rbn.mk-nu-script`, and whatever else a script needs (a jj alias, a data file) is wired in that same file.
  `jj-clone` reads its forge table at run time from `~/.config/rbn/forges.toml`, which `scripts.nix` renders from `user.forges`, the table that also drives jj's email scopes and git's `insteadOf`.
  A forge's shorthand and its real clone host both match the same row, so `github:` and `github.com` cannot resolve to different directories.
