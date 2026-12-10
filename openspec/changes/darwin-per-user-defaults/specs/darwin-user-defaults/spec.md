# Spec Delta

## Purpose

Defines where per-user macOS state is declared on nix-darwin hosts, so preferences and Homebrew ownership follow the user who wants them instead of a single host-wide `system.primaryUser`.

## ADDED Requirements

### Requirement: Darwin hosts do not depend on a primary user

A nix-darwin host's configuration SHALL NOT set any option that nix-darwin lists in `system.requiresPrimaryUser`.

#### Scenario: da-n1x requires no primary user

- **WHEN** `darwinConfigurations.da-n1x.config.system.requiresPrimaryUser` is evaluated
- **THEN** it evaluates to `[ ]`

#### Scenario: Evaluation succeeds without a primary user

- **WHEN** da-n1x is evaluated with `system.primaryUser` forced to `null`
- **THEN** `system.build.toplevel` evaluates without the primary-user assertion failing

### Requirement: Per-user preferences are written by the user's home configuration

Preferences that macOS stores in a user's own defaults domains SHALL be declared in that user's Home Manager configuration and written by that user's activation, not by nix-darwin's root activation on the user's behalf.

#### Scenario: Preference lands in the user's home configuration

- **WHEN** john's home on da-n1x is evaluated
- **THEN** the dock, Finder, trackpad, keyboard, menu-bar clock, window-manager, screenshot, accessibility, and custom-preference values previously set under `system.defaults` appear under john's `targets.darwin.defaults`

#### Scenario: ByHost preferences use the current-host domain

- **WHEN** the battery-percentage menu-bar setting is declared
- **THEN** it is set under `targets.darwin.currentHostDefaults."com.apple.controlcenter"`, not `targets.darwin.defaults`

#### Scenario: Preference values are unchanged by the move

- **WHEN** a preference other than a ByHost one is moved from `system.defaults` to the user's home configuration
- **THEN** the domain, key, and value written are the same as nix-darwin wrote before the move

### Requirement: System-scoped settings stay in the host configuration

Settings stored in system-wide domains or applied to the machine rather than a user SHALL remain in the nix-darwin host configuration.

#### Scenario: Login window and software update remain host settings

- **WHEN** da-n1x is evaluated
- **THEN** `system.defaults.loginwindow`, `system.defaults.SoftwareUpdate`, and `system.keyboard` are still set in the darwin configuration

### Requirement: Each preference has one owner

A given defaults domain key SHALL be declared in exactly one place, either the host configuration or a user's home configuration, never both.

#### Scenario: Moved key is absent from the host configuration

- **WHEN** a key such as `com.apple.dock` `autohide` is declared in john's `targets.darwin.defaults`
- **THEN** `system.defaults.dock.autohide` on da-n1x is `null`

### Requirement: Dock layout is applied as the user

The Dock layout built from aspect metadata SHALL be written to the user's own `com.apple.dock` `persistent-apps`, and the user's Dock SHALL be restarted after its domain is written so the layout takes effect on switch.

#### Scenario: Layout evaluates at the user's dock domain

- **WHEN** a user with `dock` groups is evaluated on a darwin host
- **THEN** the ordered app tiles and spacers appear in that user's `targets.darwin.defaults."com.apple.dock".persistent-apps`
- **AND** `system.defaults.dock.persistent-apps` is `null`

#### Scenario: Dock restarts after a switch

- **WHEN** the user's home activation writes the `com.apple.dock` domain
- **THEN** that user's Dock process is restarted in the same activation

### Requirement: Homebrew ownership is explicit

When Homebrew is enabled on a darwin host, its owning user SHALL be set explicitly to the user whose aspect includes the Homebrew aspect, rather than defaulting to `system.primaryUser`.

#### Scenario: Homebrew user follows the including user

- **WHEN** da-n1x is evaluated with john's aspect including the Homebrew aspect
- **THEN** `homebrew.user` is `"john"` and `"homebrew.enable"` is absent from `system.requiresPrimaryUser`
