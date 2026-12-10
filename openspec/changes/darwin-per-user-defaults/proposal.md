# Proposal

## Why

nix-darwin now activates as root, so every per-user setting it still manages (`system.defaults.*`, `CustomUserPreferences`, `homebrew.enable` without `homebrew.user`) is written for `system.primaryUser` instead.
On da-n1x about 110 options land in `system.requiresPrimaryUser`, which makes den's `primary-user` battery load-bearing on darwin and ties per-user preferences to a single host-wide account.
nix-darwin describes `system.primaryUser` as transitional, and den 0.20 is separately pushing user-driven host content out of user aspects (#694), so moving per-user state to the user's own Home Manager configuration fits both directions now.

## What Changes

- Per-user macOS preferences currently set through `system.defaults.<domain>` and `system.defaults.CustomUserPreferences` move to Home Manager's `targets.darwin.defaults` (and `targets.darwin.currentHostDefaults` for the ByHost `com.apple.controlcenter` domain), written by the user's own activation.
- The Dock layout builder in `system/dock.nix` emits `targets.darwin.defaults."com.apple.dock".persistent-apps` in the user's home instead of `system.defaults.dock.persistent-apps`.
- Home Manager activation restarts the Dock (and refreshes settings) after writing, replacing nix-darwin's `killall -u <primaryUser> Dock`.
- `homebrew.user` is set explicitly to the account that includes `<rbn/system/homebrew>` (john on da-n1x), so Homebrew no longer requires a primary user.
- Genuinely system-scoped settings stay in nix-darwin: `system.defaults.loginwindow`, `system.defaults.SoftwareUpdate`, `system.keyboard`.
- Outcome: `system.requiresPrimaryUser` on da-n1x evaluates to `[ ]`.
  Removing den's `primary-user` battery from john's aspect is out of scope; once nothing requires it, it is a separate decision.

## Capabilities

### New Capabilities

- `darwin-user-defaults`: how per-user macOS preferences and per-user package-manager ownership are expressed on nix-darwin hosts, so no darwin host depends on `system.primaryUser` for them.

### Modified Capabilities

None.

## Impact

- `modules/system/interface.nix`, `modules/system/input.nix`, `modules/system/fonts.nix`, `modules/system/dock.nix`, `modules/programs/desktop.nix` (Raycast): `macos` per-user keys move to the `hm` class (or native `homeManager` where a module shape is needed).
- `modules/system/homebrew.nix`: adds `homebrew.user`.
- `flake.tests.system.dock`: asserts the Dock layout at its new Home Manager path.
- `modules/system/AGENTS.md`: the Darwin specifics and Dock sections describe the new home of per-user defaults.
- Only da-n1x is affected; NixOS hosts do not evaluate any of these keys.
- Runtime: preferences are written by john's Home Manager activation rather than by root on john's behalf; already-applied values are unaffected until the next switch rewrites them.
