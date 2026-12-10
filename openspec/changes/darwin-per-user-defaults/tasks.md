# Tasks

## 1. Baseline

- [ ] 1.1 Save the current per-user writes as a reference: `nix eval --raw .#darwinConfigurations.da-n1x.config.system.activationScripts.userDefaults.text` and `...config.system.requiresPrimaryUser` into the scratchpad; verify both files are non-empty and the list has the ~110 entries seen today

## 2. Homebrew ownership

- [ ] 2.1 Set `homebrew.user = user.userName` in `modules/system/homebrew.nix` beside `nix-homebrew.user`; verify `homebrew.user` evaluates to `"john"` on da-n1x and `"homebrew.enable"` is gone from `system.requiresPrimaryUser`

## 3. Input preferences (`system/input.nix`)

- [ ] 3.1 Move `hitoolbox`, `magicmouse` (both domains), `trackpad` (both domains), dock gesture keys, `.GlobalPreferences`, the `NSGlobalDomain` keys and the `com.apple.symbolichotkeys` entries to `hm-macos` `targets.darwin.defaults`, leaving `system.keyboard` in `macos`; verify every moved key appears under john's `targets.darwin.defaults` with the baseline value and is `null` under `system.defaults`
- [ ] 3.2 Verify jpm268's standalone home still evaluates with no `targets.darwin` content (`nix eval` on its `homeConfigurations` entry)

## 4. Interface preferences (`system/interface.nix`)

- [ ] 4.1 Move the per-user scopes listed in design.md (dock look, Finder, clock, NSGlobalDomain, screencapture, universalaccess, WindowManager, screensaver, ActivityMonitor, LaunchServices, spaces, both `CustomUserPreferences` domains) to `hm-macos`, deriving the screenshot path from `config.home.homeDirectory` and moving the `Pictures/Screenshots/.keep` file into the same block; verify each key against the baseline and that `loginwindow` and `SoftwareUpdate` remain in `macos`
- [ ] 4.2 Move `controlcenter.BatteryShowPercentage` to `targets.darwin.currentHostDefaults."com.apple.controlcenter"`; verify it evaluates there and not under `system.defaults`
- [ ] 4.3 Sweep comments in `interface.nix` (the `CustomUserPreferences` vs `CustomSystemPreferences` note no longer applies); verify `treefmt modules/system/interface.nix` passes

## 5. Fonts and Raycast

- [ ] 5.1 Move `NSGlobalDomain.AppleFontSmoothing` in `modules/system/fonts.nix` to `hm-macos`; verify against the baseline
- [ ] 5.2 Move the Raycast `CustomUserPreferences` in `modules/programs/desktop.nix` to `hm-macos`, keeping `homebrew.casks` in `macos`; verify `com.raycast.macos` and the merged `AppleSymbolicHotKeys` (input + Raycast IDs `28`–`31`, `60`, `61`, `64`, `65`, `184`) evaluate under john's `targets.darwin.defaults`

## 6. Dock layout (`system/dock.nix`)

- [ ] 6.1 Write the built layout to `home-manager.users.${user.userName}.targets.darwin.defaults."com.apple.dock".persistent-apps` from the existing `macos` body; verify the evaluated list matches the baseline's 23 tiles and spacers
- [ ] 6.2 Add a Home Manager activation entry after `setDarwinDefaults` that runs `/usr/bin/killall Dock || true`; verify it appears in john's `home.activation` on da-n1x
- [ ] 6.3 Update `flake.tests.system.dock` to assert the layout at the home-manager path; verify `nix eval .#tests.system.dock` (or the repo's test recipe) passes
- [ ] 6.4 Update the Dock and Darwin-specifics sections of `modules/system/AGENTS.md` to say the layout and per-user defaults are written by Home Manager, and that `hm-macos` is the class for per-user defaults; verify the rule file still loads (`paths:` glob unchanged)

## 7. Integration

- [ ] 7.1 Verify `system.requiresPrimaryUser` on da-n1x evaluates to `[ ]`
- [ ] 7.2 Verify da-n1x `system.build.toplevel` evaluates with `system.primaryUser = lib.mkForce null` applied in a scratch copy
- [ ] 7.3 Compare john's generated `targets.darwin.defaults` plists with the baseline `userDefaults` script: every domain/key/value matches except the ByHost `controlcenter` move
- [ ] 7.4 After `darwin-rebuild switch` on da-n1x, spot-check `defaults read` for `com.apple.dock autohide`, `com.apple.finder FXPreferredViewStyle`, `NSGlobalDomain KeyRepeat`, and the Raycast hotkey, and confirm the Dock layout is unchanged

## Workflow follow-up

- Decide separately whether `den.batteries.primary-user` stays on `den.aspects.john` once nothing requires it.
- Archive the change after the switch on da-n1x is confirmed.
