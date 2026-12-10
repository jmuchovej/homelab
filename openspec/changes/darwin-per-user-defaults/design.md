# Design

## Context

See proposal.md for motivation.
Per-user defaults are spread across five aspects today, all in the `macos` class:

| Aspect                           | Per-user keys today                                                                                                                                                                                                                               |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `system/interface.nix`           | `dock` (look), `finder`, `menuExtraClock`, `NSGlobalDomain`, `screencapture`, `universalaccess`, `WindowManager`, `controlcenter`, `screensaver`, `ActivityMonitor`, `LaunchServices`, `spaces`, `CustomUserPreferences` (Finder, NSGlobalDomain) |
| `system/input.nix`               | `hitoolbox`, `magicmouse`, `trackpad`, `dock` (gestures), `.GlobalPreferences`, `NSGlobalDomain`, `CustomUserPreferences."com.apple.symbolichotkeys"`                                                                                             |
| `system/fonts.nix`               | `NSGlobalDomain.AppleFontSmoothing`                                                                                                                                                                                                               |
| `system/dock.nix`                | `dock.persistent-apps`, built from `user.aspects`                                                                                                                                                                                                 |
| `programs/desktop.nix` (Raycast) | `CustomUserPreferences` for `com.raycast.macos` and `com.apple.symbolichotkeys`                                                                                                                                                                   |

`interface.nix` also keeps `loginwindow` and `SoftwareUpdate`, and `input.nix` keeps `system.keyboard`; none of these are in `system.requiresPrimaryUser`.
`homebrew.nix` sets `nix-homebrew.user` and `caskArgs.appdir` from `user.userName` but leaves `homebrew.user` at its default, `system.primaryUser`.

Observed constraints:

- All five aspects are included from `den.aspects.john`, and `den.aspects.john` is also included by the standalone Linux home `jpm268` (`users/john/john.nix`).
  Any user-scope content they gain must stay off Linux, or Home Manager's `targets.darwin.defaults` platform assertion fails there.
- `dock.nix` reads `user.aspects` inside the `macos` class body because that is where den guarantees the resolved tree is frozen (`system/AGENTS.md`); deciding the layout elsewhere risks recursion.
- Home Manager writes each domain with `defaults import`.
  Tested on this machine against a scratch domain: an existing key survived the import, so it merges at the top level, matching nix-darwin's per-key `defaults write`.
  A key whose value is a dict (`AppleSymbolicHotKeys`) is replaced whole in both tools.
- Home Manager does not restart the Dock; nix-darwin runs `killall -u <primaryUser> Dock` after writing `com.apple.dock`.

## Goals / Non-Goals

**Goals:**

- Byte-equivalent preferences after the move, apart from the ByHost `controlcenter` file (see Decisions).
- Keep each aspect owning the same settings it owns now; only the class key and option path change.

**Non-Goals:**

- Removing `den.batteries.primary-user` from `den.aspects.john`, or changing how lab is made primary on NixOS.
- Adopting den 0.20's `user-host-content` migration; the class choices below are compatible with either outcome.
- Adding new preferences or changing any value.

## Decisions

### Use Home Manager's `targets.darwin.defaults`, not a hand-rolled activation script

It already writes as the user, merges per domain, supports freeform domains, and its `com.apple.dock.persistent-apps` option accepts the same `{ app = path; }` / `{ spacer.small = true; }` shape `dock.nix` already builds.
A custom `home.activation` script calling `defaults write` per key would duplicate that and lose the typed options.

### Content aspects use the `hm-macos` class

`interface.nix`, `input.nix`, `fonts.nix`, and the Raycast sub-aspect move their per-user keys from `macos` to `hm-macos` (the forwarded class guarded on `stdenv.hostPlatform.isDarwin`).
This lands the content in john's home on da-n1x and nowhere on jpm268.
It is also user-scope content, so it reaches john's home without relying on den's user-to-host transition default.

Alternative considered: keep `macos` and write `home-manager.users.${user.userName}.targets.darwin.defaults` from it, as `interface.nix` already does for the screenshots directory.
That needs no platform guard, but it remains host-class content arriving from a user aspect, which den 0.20 stops delivering unless the host opts in.

The forwarded `hm*` classes accept plain config only (`classes/aliases.nix`), which these settings are.
Values that need the user (the screenshot location, the `.keep` file) come from `config.home.homeDirectory` inside `hm-macos` instead of `user.userName`.

### The Dock builder stays in `macos` and writes into the user's home

`dock.nix` keeps reading `user.aspects` in its `macos` body and sets `home-manager.users.${user.userName}.targets.darwin.defaults."com.apple.dock".persistent-apps = layout`.
Moving the builder to a user-scope class would read `user.aspects` outside the frozen-tree guarantee.
`flake.tests.system.dock` changes its expected path to the home-manager option on the test user.

### Domain mapping follows nix-darwin's writer

`system.defaults` scopes are aliases; Home Manager wants the real domain.
The mapping comes from nix-darwin's `defaults-write.nix`:

| nix-darwin scope                                         | Home Manager domain(s)                                                                           |
| -------------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `NSGlobalDomain`, `CustomUserPreferences.NSGlobalDomain` | `NSGlobalDomain`                                                                                 |
| `.GlobalPreferences`                                     | `.GlobalPreferences`                                                                             |
| `dock`                                                   | `com.apple.dock`                                                                                 |
| `finder`, `CustomUserPreferences."com.apple.finder"`     | `com.apple.finder`                                                                               |
| `menuExtraClock`                                         | `com.apple.menuextra.clock`                                                                      |
| `hitoolbox`                                              | `com.apple.HIToolbox`                                                                            |
| `magicmouse`                                             | `com.apple.AppleMultitouchMouse` **and** `com.apple.driver.AppleMultitouchMouse.mouse`           |
| `trackpad`                                               | `com.apple.AppleMultitouchTrackpad` **and** `com.apple.driver.AppleBluetoothMultitouch.trackpad` |
| `screencapture`                                          | `com.apple.screencapture`                                                                        |
| `screensaver`                                            | `com.apple.screensaver`                                                                          |
| `spaces`                                                 | `com.apple.spaces`                                                                               |
| `universalaccess`                                        | `com.apple.universalaccess`                                                                      |
| `WindowManager`                                          | `com.apple.WindowManager`                                                                        |
| `ActivityMonitor`                                        | `com.apple.ActivityMonitor`                                                                      |
| `LaunchServices`                                         | `com.apple.LaunchServices`                                                                       |
| `controlcenter`                                          | `currentHostDefaults."com.apple.controlcenter"`                                                  |

The two-domain scopes are written to both domains from one `let`-bound attrset, so the values cannot drift.

### `controlcenter` moves to the real ByHost file

nix-darwin writes `~/Library/Preferences/ByHost/com.apple.controlcenter.plist`, without the host UUID.
Home Manager's `currentHostDefaults` uses `defaults -currentHost`, which writes the `com.apple.controlcenter.<UUID>.plist` file macOS reads.
This is the one intended behaviour change; the old UUID-less file is left in place.

### The Dock restart lives in the Dock aspect

`dock.nix` adds a Home Manager activation entry after `setDarwinDefaults` that runs `/usr/bin/killall Dock || true`.
The Dock aspect always writes `com.apple.dock`, so tying the restart to it restarts exactly when nix-darwin would have.

### `homebrew.user` is set from the including user

`homebrew.nix` sets `homebrew.user = user.userName` beside `nix-homebrew.user`.
This matches "whoever's aspect includes it" and removes `homebrew.enable` from `system.requiresPrimaryUser` (nix-darwin only lists it while `homebrew.user` is at its default priority).

## Risks / Trade-offs

- [Both nix-darwin and Home Manager write a key during the switch that moves it] → Each key is moved in the same commit it is removed from `system.defaults`; the "one owner" requirement and the `requiresPrimaryUser == [ ]` check catch leftovers.
- [`com.apple.universalaccess` refuses writes from a process without Full Disk Access] → Same constraint as today, since nix-darwin already wrote it as john; if the Home Manager activation fails on it, the activation log names the domain.
- [A Home Manager activation failure now aborts the user's activation instead of nix-darwin's] → `setDarwinDefaults` runs after `writeBoundary`, so files are already linked when it runs.
- [Preferences that need a logout or `SystemUIServer` restart to apply] → No change from today; nix-darwin restarted only the Dock.
- [den's NixOS-wide delivery-edge cycle on the current den pin] → Unrelated to this change, which only evaluates on da-n1x; verify on the den revision in use.

## Migration Plan

1. Land the change, `darwin-rebuild switch` on da-n1x.
2. Spot-check a few keys with `defaults read` (`com.apple.dock autohide`, `com.apple.finder FXPreferredViewStyle`, `NSGlobalDomain KeyRepeat`, the symbolic hotkeys for Raycast) and that the Dock layout is unchanged.
3. Rollback: revert the commit and switch; values already written remain whichever tool owns them, so rollback is safe in both directions.
