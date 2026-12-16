# hubitat-drivers Specification

## Purpose

Defines the contract for Hubitat Groovy code carried in this repository: where shared libraries and device drivers live and how they are named, that all of it belongs to the `rbn` namespace, how a driver's single-file importable bundle is produced from its source and libraries, what a file forked from upstream must retain, and what the shared message-parsing path must not do.

## Requirements

### Requirement: Hubitat code lives under `hubitat/` with lowercase names

The repository SHALL keep shared Hubitat libraries at `hubitat/libraries/<name>.groovy` and each device driver in its own directory at `hubitat/drivers/<driver>/`, whose authored source is `hubitat/drivers/<driver>/<driver>.groovy`.
`<name>` SHALL be a lowercase word naming what the library covers (kebab-case only when one word will not do) and SHALL NOT carry a `lib` suffix; `<driver>` SHALL be kebab-case.
The tree SHALL NOT contain a `vendor/` directory or any other copy of upstream code kept for reference.

#### Scenario: Library is found by its name

- **WHEN** a driver source contains `#include rbn.common`
- **THEN** the library it refers to is the file `hubitat/libraries/common.groovy`

#### Scenario: No library suffix

- **WHEN** `hubitat/libraries/` is listed
- **THEN** no filename ends in `lib.groovy` or `-lib.groovy`, and the on/off library is `switch.groovy`

#### Scenario: Driver directory holds source and bundle only

- **WHEN** `hubitat/drivers/aqara-cube-t1-pro/` is listed
- **THEN** it contains `aqara-cube-t1-pro.groovy` and `aqara-cube-t1-pro.bundled.groovy` and no file whose name is not kebab-case apart from the `.bundled.groovy` suffix

#### Scenario: No vendored upstream copies

- **WHEN** the tree under `hubitat/` is searched for a `vendor` directory or for a file declaring `namespace: 'kkossev'`
- **THEN** there are zero matches

### Requirement: Every library and driver is in namespace `rbn`

Every library under `hubitat/libraries/` SHALL declare `namespace: 'rbn'` and a `name:` equal to its filename without the `.groovy` extension.
Every driver source under `hubitat/drivers/` SHALL declare `namespace: 'rbn'` and SHALL reference libraries only as `#include rbn.<name>`.

#### Scenario: Library identity matches its file

- **WHEN** `hubitat/libraries/switch.groovy` is read
- **THEN** its `library(...)` block declares `namespace: 'rbn'` and `name: 'switch'`

#### Scenario: Driver includes only rbn libraries

- **WHEN** every `#include` line under `hubitat/drivers/` is collected
- **THEN** each has the form `#include rbn.<name>` and `hubitat/libraries/<name>.groovy` exists for it

#### Scenario: Hub accepts the library identity

- **WHEN** `hubitat/libraries/common.groovy` is saved as a library on the hub and a driver containing `#include rbn.common` is saved
- **THEN** both save without error and the driver's expanded code contains the library body

### Requirement: A driver's importable artifact is a generated bundle

For every driver source `hubitat/drivers/<driver>/<driver>.groovy` the repository SHALL contain `hubitat/drivers/<driver>/<driver>.bundled.groovy`, generated from the source and its included libraries and committed.
The bundle SHALL consist of the source with each `#include` line replaced by an empty line, so that every source line keeps its line number, followed by a `Libraries` banner comment and then each included library in include order.
Each library SHALL be delimited by `// ~~~~~ start include rbn.<name> ~~~~~` and `// ~~~~~ end include rbn.<name> ~~~~~` lines, and every line of the library body SHALL carry the suffix `// library marker rbn.<name>, line <n>` where `<n>` is that line's 1-based number in the library file.
The driver's `importUrl` SHALL point at the bundle's raw URL on this repository's default branch.

#### Scenario: Source line numbers survive bundling

- **WHEN** a driver source has `metadata {` on line 50 and five `#include` lines above it
- **THEN** line 50 of its bundle is `metadata {`

#### Scenario: Compile error maps back to a library line

- **WHEN** the hub reports an error on bundle line `L` and that line ends with `// library marker rbn.common, line 412`
- **THEN** the defect is at line 412 of `hubitat/libraries/common.groovy`

#### Scenario: Bundle drift is detected

- **WHEN** `just hubitat check` runs after a library or driver source has changed and the bundle has not been regenerated
- **THEN** it exits non-zero and names the stale bundle

#### Scenario: Bundle is current

- **WHEN** `just hubitat bundle` has run and `just hubitat check` runs with no further edits
- **THEN** it exits zero

#### Scenario: Import by URL without a package manager

- **WHEN** the driver's `importUrl` is pasted into the hub's Drivers Code import dialog
- **THEN** the hub fetches the bundle and it saves without error

### Requirement: The bundler refuses inputs it cannot bundle faithfully

Bundling SHALL fail with a message naming the offending file when a driver includes a library that does not exist under `hubitat/libraries/`, when an included library itself contains an `#include` line, or when a library contains a triple-quoted string literal (whose interior lines a trailing marker comment would corrupt).

#### Scenario: Missing library

- **WHEN** a driver contains `#include rbn.nosuch`
- **THEN** bundling exits non-zero and the message names `nosuch`

#### Scenario: Nested include

- **WHEN** a file under `hubitat/libraries/` contains a line beginning with `#include`
- **THEN** bundling any driver that includes it exits non-zero and the message names that library

#### Scenario: Triple-quoted string

- **WHEN** a file under `hubitat/libraries/` contains `'''` or `"""`
- **THEN** bundling any driver that includes it exits non-zero and the message names that library

### Requirement: Forked files retain upstream attribution

Every file under `hubitat/libraries/` or `hubitat/drivers/` derived from another repository SHALL keep that file's original copyright and license header unmodified and SHALL carry, immediately after it, a notice naming the source repository, the source path, the commit it was taken from, and that the file has been modified.
`hubitat/README.md` SHALL list every such file with the same provenance.

#### Scenario: Forked library carries provenance

- **WHEN** the header of `hubitat/libraries/common.groovy` is read
- **THEN** it contains the upstream Apache-2.0 notice naming Krassimir Kossev and a line naming `kkossev/Hubitat`, `Libraries/commonLib.groovy`, commit `0bf47407`, and that the file is modified

#### Scenario: README enumerates the fork

- **WHEN** `hubitat/README.md` is read
- **THEN** it lists each forked library and driver with its upstream path and commit

### Requirement: The shared parse path performs no Tuya pre-processing

The shared library's message handler SHALL dispatch an incoming Zigbee message by cluster without first attempting Tuya-specific parsing, SHALL treat cluster `0xEF00` as an unknown cluster, and SHALL expose no Tuya command, datapoint, or time-synchronisation surface.
Aqara/Xiaomi handling SHALL be unaffected.

#### Scenario: Ordinary cluster report is dispatched directly

- **WHEN** an attribute report for cluster `0x0001` (power configuration) arrives with debug logging enabled
- **THEN** the log shows the message dispatched to the battery handler and contains no line mentioning Tuya

#### Scenario: Tuya cluster is unknown

- **WHEN** a message on cluster `0xEF00` arrives with debug logging enabled
- **THEN** the log reports an unknown cluster and no datapoint processing occurs

#### Scenario: Tuya surface is absent from the fork

- **WHEN** the non-comment lines of `hubitat/libraries/` are searched for `EF00`, `tuyaBlackMagic`, `sendTuyaCommand`, `syncTuyaDateTime`, `isTuya(`, or `tuyaTest`
- **THEN** there are zero matches (the retained upstream version-history comments and the provenance notices may still name them)

#### Scenario: Aqara handling remains

- **WHEN** the Aqara Cube T1 Pro reports on cluster `0xFCC0`
- **THEN** the report is parsed and the corresponding events are emitted as before the fork

### Requirement: Command lists are dispatched as a single hub action

A list of Zigbee commands produced by a library or driver method SHALL be sent to the hub as one dispatch containing every command, not as one dispatch per command.

#### Scenario: Refresh is one dispatch

- **WHEN** `refresh` is invoked on a device using the forked libraries with debug logging enabled
- **THEN** the log contains exactly one `sendZigbeeCommands: sent cmd=` line for that refresh, whose list holds every read command issued

### Requirement: The Aqara Cube T1 Pro driver is ported to the fork

The repository SHALL carry the Aqara Cube T1 Pro driver as `hubitat/drivers/aqara-cube-t1-pro/`, built on the `rbn` libraries, declaring the same fingerprints as upstream (model `lumi.remote.cagl02`, manufacturer `LUMI`) and the same commands, attributes, and hooks, so that a Cube that pairs is offered this driver and behaves as it did on the upstream driver.

#### Scenario: Bundle compiles on the hub

- **WHEN** `aqara-cube-t1-pro.bundled.groovy` is saved under Drivers Code
- **THEN** it saves without error and appears as `Aqara Cube T1 Pro` in namespace `rbn`

#### Scenario: Public surface is unchanged

- **WHEN** the ported source is diffed against upstream `Aqara_Cube_T1_Pro.groovy`
- **THEN** the only differing hunks are the `#include` lines, `namespace`, `importUrl`, the provenance block, and the version-history/timestamp lines; every `capability`, `attribute`, `command`, `fingerprint`, and `custom*` method is identical

#### Scenario: Paired Cube produces the same events

- **WHEN** a Cube paired to the `rbn` driver is flipped, shaken, rotated left, and rotated right
- **THEN** it emits `pushed`, `doubleTapped`, `held`, and `released` button events respectively, with `cubeSide`, `angle`, and `sideUp` updated as before

### Requirement: The Hubitat tree has a scoped agent rule

`hubitat/AGENTS.md` SHALL exist with `paths:` frontmatter matching `hubitat/**` and SHALL be reachable at `.agents/rules/hubitat.md` as a relative symlink, following the repository's rule-linking convention.

#### Scenario: Rule applies to Hubitat files

- **WHEN** a file under `hubitat/` is edited in an agent session
- **THEN** the rule at `.agents/rules/hubitat.md` resolves to `hubitat/AGENTS.md` and its glob matches the file

#### Scenario: Rule does not load elsewhere

- **WHEN** a file under `modules/` is edited
- **THEN** the `hubitat/**` glob does not match it

### Requirement: `hubitat/` is a self-contained uv workspace member and an importable package

`hubitat/` SHALL be a uv workspace member with its own `pyproject.toml` declaring its dependencies and no build system, listed in the root `pyproject.toml`'s `[tool.uv.workspace]`, sharing the root lockfile.
The directory itself SHALL be the importable package (`hubitat/__init__.py`, `hubitat/__main__.py`), with its command-line entry point `python -m hubitat`, run from the repository root as `uv run --package hubitat -m hubitat <command>`.
It SHALL NOT import from `src/homelab/` and `src/homelab/` SHALL NOT import from it, and the root `pyproject.toml` SHALL change only by the workspace stanza.
Data directories under `hubitat/` (`libraries/`, `drivers/`, `bundles/`, `apps/`) SHALL be located relative to the package file, not the working directory.

#### Scenario: Module runs from the repo root

- **WHEN** `uv run --package hubitat -m hubitat --help` is run at the repository root
- **THEN** it exits zero and lists `bundle`, `check`, `push`, `probe`, and `bump`

#### Scenario: Member is virtual and shares the lock

- **WHEN** `hubitat/pyproject.toml` and the root `pyproject.toml` are read after `uv lock`
- **THEN** the member has no `[build-system]`, the root names it under `[tool.uv.workspace].members`, there is exactly one `uv.lock` in the repository, and the root's `[project]` and `[dependency-groups]` are unchanged

#### Scenario: No coupling to the homelab CLI

- **WHEN** `rg -n 'from homelab|import homelab' hubitat/` and `rg -n 'hubitat' src/homelab/` are run
- **THEN** both are empty

#### Scenario: Works from another directory

- **WHEN** `uv run --directory <repo> --package hubitat -m hubitat check` is run from outside the repository
- **THEN** it finds `hubitat/drivers/` and `hubitat/libraries/` and exits with the same result as when run from the root

### Requirement: `bundle` and `check` keep the bundler contract

`bundle [SOURCE…]` SHALL produce the same bundles the previous script did (include lines blanked, single `Libraries` banner, per-library markers), and `check` SHALL exit non-zero naming every stale bundle.
When a `packageManifest.json` exists beside a driver source, `check` SHALL additionally validate it per the manifest requirements and name the file on failure.
`hubitat/scripts/` SHALL no longer exist.

#### Scenario: Bundle output is unchanged by the move

- **WHEN** `bundle` is run on the Aqara Cube T1 Pro source
- **THEN** the resulting `aqara-cube-t1-pro.bundled.groovy` is byte-identical to the one committed by `hubitat-rbn-libraries`

#### Scenario: Script location is gone

- **WHEN** `hubitat/` is listed
- **THEN** there is no `scripts/` directory and `bundle.py` is a module of the package

### Requirement: `push` installs or updates drivers on the hub idempotently

`push [DRIVER…] [--dry-run]` SHALL, for each selected driver (default: all), read the hub's list of user drivers, match by name and namespace `rbn`, and either create the driver from its bundle when absent or update it when present.
Before updating it SHALL fetch the hub's current source and SHALL skip the driver, reporting "unchanged", when that source equals the bundle.
`--dry-run` SHALL report what would happen and send no writes.
It SHALL log in first when the hub reports security enabled, SHALL fail with a clear message when `HUBITAT_URL` is unset or the hub is unreachable, and SHALL never write anything outside namespace `rbn`.

#### Scenario: First push creates

- **WHEN** no driver named `Aqara Cube T1 Pro` exists in namespace `rbn` on the hub and `push aqara-cube-t1-pro` runs
- **THEN** the hub's Drivers Code gains it, with source equal to the committed bundle, and the command reports "created"

#### Scenario: Re-push is a no-op

- **WHEN** `push` runs again with no change to the bundle
- **THEN** no write request is sent and the command reports "unchanged"

#### Scenario: Changed bundle updates in place

- **WHEN** a library is edited, `bundle` is run, and `push` runs
- **THEN** the hub driver keeps its code id and its source equals the new bundle, and the command reports "updated"

#### Scenario: Dry run writes nothing

- **WHEN** `push --dry-run` runs with one stale driver
- **THEN** it reports that driver as "would update" and the hub's source is unchanged afterwards

#### Scenario: Missing hub address

- **WHEN** `push` runs without `HUBITAT_URL` in the environment
- **THEN** it exits non-zero with a message naming `HUBITAT_URL` and `secretspec`, and no network request is made

### Requirement: `probe` compile-checks every library on the hub

`probe` SHALL generate, in a temporary location, a driver source that includes every library under `hubitat/libraries/`, bundle it, push it to the hub as `rbn include-all probe`, report success or the hub's compile error with the library line resolved through the bundle's marker, and delete the probe driver from the hub whether or not compilation succeeded.
It SHALL leave no file in the repository.

#### Scenario: All libraries compile

- **WHEN** `probe` runs against a hub where every library compiles
- **THEN** it reports success, and afterwards the hub has no driver named `rbn include-all probe`

#### Scenario: A library fails to compile

- **WHEN** a syntax error is introduced into `hubitat/libraries/button.groovy` and `probe` runs
- **THEN** it exits non-zero naming `button.groovy` and the offending line number, and the probe driver is still removed from the hub

### Requirement: `bump` changes a driver's version in every place that must agree

`bump DRIVER VERSION` SHALL rewrite the driver source's `version()` string and `timeStamp()`, rewrite `version` and `dateReleased` in a sibling `packageManifest.json` when one exists, and regenerate the bundle, so that `check` passes immediately afterwards.

#### Scenario: Bump keeps check green

- **WHEN** `bump aqara-cube-t1-pro 3.3.1` runs
- **THEN** `version()` reads `3.3.1`, the manifest (if present) reads `3.3.1` with today's `dateReleased`, the bundle is regenerated, and `check` exits zero

### Requirement: Hub access is configured through secretspec

A root `secretspec.toml` SHALL declare `HUBITAT_URL` as required and `HUBITAT_USERNAME` and `HUBITAT_PASSWORD` as optional.
Commands that contact the hub SHALL read only these variables, SHALL use the credentials only when the hub reports security enabled, and SHALL never print them.

#### Scenario: secretspec explains what is missing

- **WHEN** `secretspec check --explain` is run before any secret is configured
- **THEN** it lists `HUBITAT_URL` as missing and the two credentials as optional

#### Scenario: Credentials are not logged

- **WHEN** `push` runs with verbose output against a secured hub
- **THEN** the output contains the hub URL and request paths but never the username or password

### Requirement: The package has tests for everything that does not need a hub

`hubitat/tests/` SHALL contain pytest tests covering bundling (line preservation, banner once, markers, the three refusal cases), manifest validation (agreement, version drift, wrong location, wrong identity, non-UUID id, dangling index entry), and `bump`.
They SHALL run with `uv run --package hubitat python -m pytest hubitat/tests` from the repository root and SHALL NOT contact a hub.

#### Scenario: Tests pass offline

- **WHEN** `uv run --package hubitat python -m pytest hubitat/tests` runs with no network
- **THEN** every test passes

### Requirement: Each driver ships a Hubitat Package Manager manifest

Every driver directory `hubitat/drivers/<driver>/` SHALL contain a `packageManifest.json` whose single `drivers[]` entry has `namespace` `rbn`, a `name` equal to the driver's `definition` name, a `location` that is the raw GitHub URL of `hubitat/drivers/<driver>/<driver>.bundled.groovy` on the repository's default branch, and a stable UUID `id` that is never changed once published.
The manifest's `version` SHALL equal the driver's `version()`.
`just hubitat check` SHALL exit non-zero, naming the file, when any of these disagree.

#### Scenario: Manifest agrees with its driver

- **WHEN** a driver's `version()` is `0.1.0`, its manifest `version` is `0.1.0`, and the manifest `location` names the bundle beside it
- **THEN** `just hubitat check` exits zero

#### Scenario: Version drift is refused

- **WHEN** a driver's `version()` is changed to `0.1.1` and its manifest still says `0.1.0`
- **THEN** `just hubitat check` exits non-zero and names that `packageManifest.json`

#### Scenario: Wrong location or identity is refused

- **WHEN** a manifest's `location` does not end in `/hubitat/drivers/<driver>/<driver>.bundled.groovy`, or its `name`/`namespace` differ from the driver's `definition`
- **THEN** `just hubitat check` exits non-zero and names that `packageManifest.json`

#### Scenario: Install from a manifest URL

- **WHEN** the manifest's raw URL is pasted into HPM → Install → From a URL
- **THEN** HPM installs the bundle under Drivers Code with the driver's name in namespace `rbn`, and reports no error

### Requirement: The tree publishes a Hubitat Package Manager repository index

`hubitat/repository.json` SHALL list every driver's manifest as a package entry with a stable UUID `id`, a `category` and `tags` drawn from HPM's published lists, and a `location` that is the manifest's raw GitHub URL.
`just hubitat check` SHALL exit non-zero when an entry's manifest file does not exist in the tree or when a manifest in the tree is missing from the index.

#### Scenario: Added as a custom repository

- **WHEN** the index's raw URL is added under HPM → Package Manager Settings → Add a custom repository
- **THEN** every package in the index appears in HPM's Install list

#### Scenario: Version bump surfaces as an update

- **WHEN** a driver's `version()` and manifest `version` are raised together, the bundle regenerated, and the commit pushed
- **THEN** HPM's Update check lists that package as having a new version

#### Scenario: Dangling index entry is refused

- **WHEN** `repository.json` names a manifest path that does not exist under `hubitat/drivers/`
- **THEN** `just hubitat check` exits non-zero and names the entry

### Requirement: A minimal VZM31-SN driver covers the standard clusters

The repository SHALL carry `hubitat/drivers/inovelli-vzm31-sn/` with a driver named `Inovelli Dimmer (Blue, VZM31-SN)` in namespace `rbn`, built on `rbn.common`, `rbn.switch`, `rbn.level`, `rbn.meter`, `rbn.reporting`, and `rbn.button`, declaring the upstream fingerprints for model `VZM31-SN` manufacturer `Inovelli`.
On a paired dimmer it SHALL switch and dim from the hub, reflect physical switching and dimming, report energy in kWh (device value ÷ 100) and power in W (device value ÷ 10), and send no Configure Reporting commands unless Configure is explicitly invoked.
It SHALL recognise Inovelli's private cluster `0xFC31`: attribute reports on it are parameter values and are parsed; scene commands on it are button events as the button-map requirement specifies; commands on it that the driver does not implement (LED events, and scene commands for buttons or gestures outside the button map) are logged at debug level and produce no event and no error.

#### Scenario: Hub control round-trips

- **WHEN** `on`, `off`, and `setLevel(40)` are sent from the device page
- **THEN** the dimmer responds and `switch` and `level` events reflect the new state

#### Scenario: Physical control is reflected

- **WHEN** the paddle is pressed up, pressed down, and held to dim
- **THEN** `switch` and `level` events update with `type: physical`

#### Scenario: Refresh is one dispatch covering all four readings

- **WHEN** `refresh` is invoked with debug logging on
- **THEN** exactly one `sendZigbeeCommands: sent cmd=` line appears for it, its list reads on/off, level, `0x0702:0x0000`, and `0x0B04:0x050B`, and `switch`, `level`, `energy`, and `power` events follow

#### Scenario: Metering scale is correct

- **WHEN** the dimmer reports `0x0B04:0x050B` raw `0x0096` (150) and `0x0702:0x0000` raw `0x000000000A28` (2600)
- **THEN** `power` is `15.0` W and `energy` is `26.00` kWh

#### Scenario: Private cluster is ignored, not errored

- **WHEN** a `0xFC31` command arrives that is not a scene command, or a scene command whose button byte is outside 1–3 (an aux-switch button) or whose gesture byte is outside 0–6
- **THEN** the log shows at most a debug line naming `0xFC31` and the raw data, no warning, no `error` line, and no button event

#### Scenario: No reporting changes without Configure

- **WHEN** the device is moved onto the driver, refreshed, switched, and dimmed, and Configure is never pressed
- **THEN** the debug log contains no Configure Reporting command for `0x0702` or `0x0B04`

### Requirement: Validation status names what was verified and where

`hubitat/README.md` SHALL state, per library, whether it has been runtime-verified and on which device and date, or that it is compile-verified only.
A driver SHALL NOT be described as validated for behaviour that was not exercised.

#### Scenario: Status matrix after the dimmer run

- **WHEN** the VZM31-SN validation has completed and no Cube has paired
- **THEN** the README lists `common`, `switch`, `level`, `meter`, `reporting` as runtime-verified on a VZM31-SN with the date, and `xiaomi`, `button`, `battery` as compile-verified only

#### Scenario: Status matrix after a Cube pairs

- **WHEN** the gated Cube scenarios have been run
- **THEN** the README lists `xiaomi`, `button`, and `battery` as runtime-verified on the Cube with the date

### Requirement: VZM31-SN parameters are preferences whose source of truth is the device

The driver SHALL expose a defined set of Inovelli parameters as device preferences: smart-bulb mode (52), switch mode (258), dimming and ramp speeds (1–8), minimum and maximum level (9–10), auto-off timer (12), default and power-restore levels (13–15), power and energy reporting (18–20), button press delay (50), local protection (256), and LED-bar colour, intensity, notification, and scaling for the bar as a whole (95–100).
Read-only parameters (power source 21, aux learn values 30–31, internal temperature 32, overheat 33, remote protection 257) SHALL be reported as attributes or state, never offered for editing.
The driver SHALL read every exposed parameter from the device when the driver is first selected and on `refresh`, and SHALL set each preference to the value the device reports.
Saving preferences SHALL write only parameters whose preference value differs from the value last read from the device, and SHALL read each written parameter back.
Neither `configure` nor saving preferences SHALL write a parameter the user has not changed, so defaults are never applied over a device's existing configuration.

#### Scenario: Preferences reflect the device after selection

- **WHEN** a dimmer with smart-bulb mode on and a 1.0 s remote dimming speed is moved onto the driver and `refresh` is pressed
- **THEN** the smart-bulb-mode preference shows on and the remote dimming speed shows 1.0 s without the user saving anything, and the log contains no parameter write

#### Scenario: Only the changed parameter is written

- **WHEN** the user changes only the maximum level to 90 and saves preferences
- **THEN** the log shows one `0xFC31` write for parameter 10, one read of parameter 10, and no write of any other parameter

#### Scenario: Configure does not reset a unit

- **WHEN** `configure` is pressed on a dimmer whose smart-bulb mode is on and whose bindings are in place
- **THEN** no parameter write appears in the log, smart-bulb mode is still on, and the bindings are unchanged

#### Scenario: Read-only parameters are visible but not editable

- **WHEN** the device reports internal temperature (32) and power source (21)
- **THEN** both appear as attributes on the device page and neither appears among the editable preferences

### Requirement: VZM31-SN group bindings are commands with a verifiable result

The driver SHALL offer commands to bind and to unbind the switch's remote endpoint (endpoint 2) to a 16-bit Zigbee group for the on/off (`0x0006`) and level (`0x0008`) clusters, and a command to read the switch's binding table back, reporting each entry's source endpoint, cluster, and destination (group id or device address and endpoint) as a device attribute and in the log.
Binding and unbinding SHALL be issued as one dispatch each.
The driver SHALL also accept raw binding commands through a `bind(cmds)` relay for tools that construct them.
`configure` SHALL create the switch's reporting bindings to the hub — on/off and level from endpoint 1 with reporting configuration, and the private cluster from endpoints 1 and 2 — and nothing else; the bind-to-group command SHALL reapply the same bindings, so a switch that has been configured or bound reports paddle actions to the hub.

#### Scenario: Configure installs hub reporting and nothing else

- **WHEN** `configure` is pressed on a switch whose binding table lacks on/off and level bindings to the hub
- **THEN** the table read back afterwards contains endpoint 1 on/off, level, and private-cluster bindings and an endpoint 2 private-cluster binding to the hub, no parameter write appears in the log, and a following paddle press produces `switch`/`level` events with `type: physical`

#### Scenario: Binding to a group is recorded on the switch

- **WHEN** the bind-to-group command is invoked with group `0x1234` and the binding table is then read back
- **THEN** the table reports two entries from endpoint 2 to group `0x1234`, one for `0x0006` and one for `0x0008`, and the log shows a bind success response for each

#### Scenario: Unbinding removes exactly those entries

- **WHEN** the unbind-from-group command is invoked with the same group and the binding table is read back
- **THEN** neither entry is present and any other entries are unchanged

#### Scenario: Read-back is the truth, not the last command

- **WHEN** the binding table is read on a switch that was never bound
- **THEN** the driver reports an empty table rather than any previously requested binding

### Requirement: A switch-plus-bulbs unit operates without the hub

With smart-bulb mode on, the switch bound to a Zigbee group, and the unit's bulbs members of that group, the paddle SHALL turn the bulbs on and off and dim them with no hub involvement, and this SHALL hold while the hub is rebooting or offline.
The switch's own `switch` and `level` attributes SHALL reflect the paddle's last action, and its `power` and `energy` SHALL continue to meter the load.
Hub-initiated control of the unit's light output SHALL be through the bulb group; hub-initiated changes to the bulbs are not required to be reflected on the switch.

#### Scenario: Paddle controls the bulbs with the hub down

- **WHEN** the hub is rebooted and, while it is unreachable, the paddle is pressed down, pressed up, and held to dim
- **THEN** the unit's bulbs turn off, turn on, and dim accordingly, and after the hub returns the switch reports the resulting `switch` and `level`

#### Scenario: Group control from the hub moves all bulbs together

- **WHEN** the unit's group device is set to level 30 from the hub
- **THEN** every bulb in the unit changes to 30 in one multicast and the switch's power reading follows the new load

#### Scenario: Smart-bulb mode keeps the bulbs powered

- **WHEN** the paddle is pressed down on a unit with smart-bulb mode on
- **THEN** the bulbs turn off by command and remain powered, and the switch's relay does not open

### Requirement: The unit is documented for operators and Home Assistant

`hubitat/README.md` SHALL describe how a unit is assembled (smart-bulb mode, the bulb group through Hubitat's Groups and Scenes app with Zigbee group messaging, the bind-to-group command, and the read-back check), what to do when a bulb is replaced, and the Home Assistant convention that light control targets the bulb group while the switch provides paddle state and metering.
`hubitat/AGENTS.md` SHALL state the device-is-truth rule for parameters and that Configure must never write defaults.

#### Scenario: Replacing a bulb has a written procedure

- **WHEN** an operator reads the README after replacing one bulb in a unit
- **THEN** they find the steps that return the unit to a verified state, ending with the binding-table read-back and a paddle test

### Requirement: VZM31-SN paddle and config gestures are button events

The driver SHALL turn each Inovelli scene command into exactly one physical button event.
Buttons 1, 2, and 3 SHALL be the down paddle, the up paddle, and the config button.
On those buttons a single tap SHALL be `pushed`, a double tap `doubleTapped`, a hold `held`, and the end of a hold `released`.
Three, four, and five taps SHALL be `pushed` on buttons 4–6, 7–9, and 10–12 respectively, in the same down, up, config order.

#### Scenario: Up single tap

- **WHEN** the up paddle is tapped once (scene data `[02, 00]`)
- **THEN** one `pushed` event with value `2` and `type: physical` is sent

#### Scenario: Down single tap

- **WHEN** the down paddle is tapped once (scene data `[01, 00]`)
- **THEN** one `pushed` event with value `1` and `type: physical` is sent

#### Scenario: Config single tap

- **WHEN** the config button is tapped once (scene data `[03, 00]`)
- **THEN** one `pushed` event with value `3` and `type: physical` is sent

#### Scenario: Double tap

- **WHEN** the up paddle is double-tapped (scene data `[02, 03]`)
- **THEN** one `doubleTapped` event with value `2` is sent and no `pushed` event

#### Scenario: Hold and release

- **WHEN** the up paddle is held and then let go (scene data `[02, 02]` then `[02, 01]`)
- **THEN** a `held` event with value `2` is sent, followed by a `released` event with value `2`

#### Scenario: Multi-tap uses the extra buttons

- **WHEN** the down paddle is tapped three times, the up paddle four times, and the config button five times (scene data `[01, 04]`, `[02, 05]`, `[03, 06]`)
- **THEN** `pushed` events with values `4`, `8`, and `12` are sent, one per gesture

### Requirement: The VZM31-SN driver announces its buttons

The driver SHALL declare the pushable, double-tappable, holdable, and releasable button capabilities and SHALL report `numberOfButtons` as `12` and its supported button values as `pushed`, `doubleTapped`, `held`, and `released`, on install and on initialize, so a consumer can enumerate the buttons before any is pressed.

#### Scenario: Buttons are known before the first press

- **WHEN** the driver is selected for a dimmer and `refresh` is pressed, before any paddle press
- **THEN** the device page shows `numberOfButtons` `12` and the four supported button values, and the capabilities list includes the four button capabilities

### Requirement: The button map is documented

`hubitat/README.md` SHALL give the VZM31-SN button map (buttons 1–12 by paddle and gesture) and SHALL state that a single tap is reported only after the button-press delay set by parameter 50, during which the switch waits for further taps.
`hubitat/AGENTS.md` SHALL state that scene commands are decoded into button events and which `0xFC31` commands remain ignored.

#### Scenario: An operator can write an automation from the README

- **WHEN** an operator reads the README to trigger an automation on an up-paddle double tap
- **THEN** the README names button `2`, event `doubleTapped`, and the parameter 50 delay without the operator reading the driver source

### Requirement: The pressure cluster is dispatched like any other standard cluster

The shared message handler SHALL recognise cluster `0x0403` (Pressure Measurement) so that a report on it reaches a driver's pressure parser rather than being logged as an unknown cluster.
A driver that measures pressure SHALL emit `pressure` in hPa from attribute `0x0000` and SHALL ignore values outside 500–2000 hPa.

#### Scenario: Pressure report reaches the driver

- **WHEN** a weather sensor reports `0x0403:0x0000` raw `0x03F9` (1017) with debug logging on
- **THEN** a `pressure` event of `1017` hPa is emitted and the log contains no unknown-cluster warning for `0x0403`

#### Scenario: Implausible pressure is dropped

- **WHEN** the sensor reports `0x0403:0x0000` raw `0x0000`
- **THEN** no `pressure` event is emitted and the log notes the ignored value

### Requirement: The legacy Xiaomi struct yields battery events

For a device whose model begins with `lumi`, the shared libraries SHALL decode Basic-cluster attributes `0xFF01` and `0xFF02` as the Xiaomi tag/type/value struct and SHALL emit `batteryVoltage` in volts from the voltage tag (millivolts on the wire), plus `battery` as a percentage when voltage-to-percent conversion is enabled, through the same battery path the Power Configuration cluster uses.
The struct SHALL be decoded from its bytes regardless of the device typing it as a character string, whether it arrives as the report's primary attribute (periodic check-in) or as an additional attribute of the model report (button press).
Tags of every fixed-length type, boolean included, SHALL decode to their values.
Tags the shared libraries do not interpret SHALL be offered to the driver and otherwise logged at debug, never as an error.

#### Scenario: Hourly check-in reports battery

- **WHEN** a sensor sends its periodic `0xFF01` report whose voltage tag reads `0x0BD1` (3025 mV)
- **THEN** `batteryVoltage` is `3.0` V, `battery` is a percentage derived from it, `lastBattery` is updated, and the log shows the struct parsed with no warning

#### Scenario: Both arrival forms decode

- **WHEN** a `0xFF01` struct arrives with debug logging on, once as the primary attribute of a periodic report and once inside the model report a button press sends
- **THEN** each `parseXiaomiLegacyStruct` debug line lists the same decoded tags, including the boolean contact tag `0x64` as `0` or `1`, and the decoder is not applied to a non-Xiaomi device's `0xFF01`

#### Scenario: Unknown tags are quiet

- **WHEN** the struct carries a tag the libraries do not interpret
- **THEN** the log shows at most a debug line naming the tag, and no `error` or `warn` line results from it

### Requirement: Contact comes from the On/Off cluster without a switch capability

A door/window sensor driver SHALL emit `contact` (`open` when the On/Off attribute is `1`, `closed` when `0`) from cluster `0x0006` attribute `0x0000`, SHALL declare `ContactSensor`, and SHALL NOT declare `Switch` or `Actuator` nor offer `on`/`off` commands.
The same `contact` value carried in the periodic struct SHALL update the attribute so that a missed report is corrected at the next check-in.

#### Scenario: Open and close are reflected

- **WHEN** the magnet is separated from the sensor and then returned
- **THEN** a `contact: open` event follows the first action and `contact: closed` the second, each with `type: physical`

#### Scenario: No switch surface

- **WHEN** the device page of a sensor on the driver is inspected
- **THEN** its capabilities list `ContactSensor` and `Battery` and not `Switch`, and no `on` or `off` command button is shown

#### Scenario: Check-in corrects contact

- **WHEN** the periodic struct reports the contact tag as `1` while the attribute reads `closed`
- **THEN** `contact` becomes `open`

### Requirement: Drivers for the WSDCGQ11LM and MCCGQ11LM carry the upstream fingerprints

The repository SHALL carry `hubitat/drivers/aqara-wsdcgq11lm/` with a driver named `Aqara Temperature and Humidity Sensor (WSDCGQ11LM)` declaring fingerprint manufacturer `LUMI` model `lumi.weather` (`inClusters 0000,0003,FFFF,0402,0403,0405`, `outClusters 0000,0004,FFFF`), and `hubitat/drivers/aqara-mccgq11lm/` with a driver named `Aqara Door and Window Sensor (MCCGQ11LM)` declaring fingerprint manufacturer `LUMI` model `lumi.sensor_magnet.aq2` (`endpointId 01`, `profileId 0104`, `deviceId 5F01`, `inClusters 0000,0003,FFFF,0006`, `outClusters 0000,0004,FFFF`), both in namespace `rbn`, each with a manifest, an index entry, and a committed bundle.
The weather driver SHALL emit `temperature`, `humidity`, and `pressure` with user offsets applied to the first two; its preference page SHALL offer the offsets, and no reporting-interval setting SHALL be written to the device.
`refresh` on either driver SHALL be one dispatch of its standard reads, and `configure` SHALL send no command.
The tree SHALL contain no driver directory named for a seller's listing code.

#### Scenario: Paired sensor is offered the driver

- **WHEN** a `lumi.weather` or `lumi.sensor_magnet.aq2` device joins the hub with the drivers installed
- **THEN** the hub selects the matching `rbn` driver by fingerprint

#### Scenario: Weather readings carry offsets

- **WHEN** the temperature offset is set to `-0.5`, preferences are saved, and the sensor reports `0x0402:0x0000` raw `0x0960` (24.00 °C) and `0x0405:0x0000` raw `0x1388` (50.00 %)
- **THEN** `temperature` is `23.5` in the hub's scale and `humidity` is `50` % RH

#### Scenario: No reporting intervals are written

- **WHEN** the weather driver's preferences are saved with Advanced Options on, and `configure` is then pressed
- **THEN** the page shows the temperature and humidity offsets, and the log shows `configure` sent no command

#### Scenario: Refresh is one dispatch

- **WHEN** `refresh` is invoked on the weather driver with debug logging on
- **THEN** exactly one `sendZigbeeCommands: sent cmd=` line appears, listing reads of `0x0402`, `0x0403`, and `0x0405`; a reply is not required, and a sleeping device yields only the library's no-response warning

#### Scenario: Aqara directories are named for the model

- **WHEN** `hubitat/drivers/` is listed
- **THEN** the Aqara directories are `aqara-cube-t1-pro`, `aqara-wsdcgq11lm`, and `aqara-mccgq11lm`, none carries a seller's code such as `t007`, and `just hubitat check` exits zero

### Requirement: Check-in-only devices get an honest health status

A driver for a device that only reports on its own schedule SHALL use the activity-based health check, SHALL default its check interval to one hour on full initialisation, and SHALL report `healthStatus: offline` once the library's missed-check threshold is reached and `online` again on the next message, with no operator action.
`hubitat/README.md` SHALL state that a driver swap needs one Save Preferences, with the interval chosen in it, before any check is scheduled.

#### Scenario: Silence becomes offline

- **WHEN** a sensor's battery is removed and the check interval is 2 minutes
- **THEN** `healthStatus` becomes `offline` within 8 minutes, and after the battery is replaced and the sensor's button pressed it becomes `online` on that message

#### Scenario: Scheduling is confirmed on save

- **WHEN** the interval is set to Every 1 Hour and preferences are saved
- **THEN** the log shows the health check scheduled every 60 minutes by the activity method

#### Scenario: Polling is not used

- **WHEN** the health check runs on a sleeping sensor
- **THEN** no read or ping is sent to the device for the check

### Requirement: Validation status covers the two new libraries

`hubitat/README.md` SHALL carry `temperature` and `humidity` rows in the validation-status matrix, each `compile-verified` until a paired WSDCGQ11LM has exercised them and `runtime-verified` with the device and date afterwards, and SHALL list both forked libraries in the attribution table with upstream path and commit.
The `xiaomi` attribution row SHALL name the legacy-struct decoder rather than "identity only".

#### Scenario: Matrix after the weather run

- **WHEN** the WSDCGQ11LM validation has completed
- **THEN** the README lists `temperature` and `humidity` as runtime-verified on WSDCGQ11LM with the date, ten rows in all

#### Scenario: Attribution is current

- **WHEN** the attribution table is read
- **THEN** it has rows for `libraries/temperature.groovy` (`Libraries/temperatureLib.groovy`, `0bf47407`) and `libraries/humidity.groovy` (`Libraries/humidityLib.groovy`, `0bf47407`), and the `xiaomi` row's modification column names the `0xFF01` decoder
