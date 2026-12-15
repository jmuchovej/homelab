---
paths:
  - "hubitat/**"
---

# hubitat — Hubitat libraries and drivers (namespace `rbn`)

Groovy for the Hubitat Elevation hub, plus the Python package that moves it there.
Libraries are forked from `kkossev/Hubitat` (see **Provenance**); drivers are authored here against them.
Nothing under this tree is evaluated by Nix or run in CI; the hub compiles a driver when it is saved, and that save is the only compile check that exists — `probe` and `push` are how that save happens from the repo.

## Layout and the source-vs-bundle rule

```
hubitat/
├── pyproject.toml, __init__.py, __main__.py   # uv workspace member; the directory IS the package
├── cli.py, bundle.py, manifest.py, hub.py, push.py, bump.py
├── tests/                           # pytest, offline (hub traffic goes through httpx.MockTransport)
├── justfile                         # thin recipes over `uv run --package hubitat -m hubitat`
├── libraries/<name>.groovy          # one Hubitat library each, namespace rbn
├── drivers/<driver>/<driver>.groovy          # authored source, #include rbn.<name>
├── drivers/<driver>/<driver>.bundled.groovy  # GENERATED — the distribution form (importUrl / HPM)
├── drivers/<driver>/packageManifest.json     # HPM manifest (when the driver is packaged)
├── bundles/                         # Hubitat "Bundle" zips (HPM etc.), unrelated to *.bundled.groovy
└── apps/, drivers/*.groovy          # third-party code kept verbatim; not on the rbn libraries
```

- Edit `libraries/*.groovy` and `drivers/<d>/<d>.groovy` only.
  **Never edit a `.bundled.groovy`** — run `just hubitat bundle` and commit the result.
  `just hubitat check` exits non-zero naming any stale bundle or any manifest that disagrees with its driver.
- **Our hubs run the sources.** Hubitat stores a driver's `#include` lines verbatim and resolves them against its Libraries Code at compile time, so `push` sends the driver source after the libraries it includes.
  The bundle exists for hubs that are not ours: the Import button and HPM fetch one file and cannot install libraries.
- The bundle is the driver source with every `#include` line replaced by a one-line comment naming the bundle line of that library's start marker (driver line numbers are identical in source and bundle), then each library between `// ~~~~~ start include rbn.<name> ~~~~~` / `end include` markers **reduced to its code**: comment-only lines dropped, trailing comments removed, every kept line suffixed `// rbn.<name>#L<n>` with its source line.
  The one comment kept per library is its header block (licence and attribution notice, retained as Apache-2.0 requires), with the changelog collapsed to a `Changelog:` link into the source on `main`.
  A hub compile error on a bundle line therefore names the library line; `probe` does that mapping for you.
  The comment stripper (`strip_comments`) is a three-state line scanner, not a parser; it relies on the libraries having no slashy strings or regex literals (`/…/`), which is true today — `rg '=~|~/' libraries/` before adding one.
- Bundles are committed because a driver's `importUrl` (and its HPM manifest `location`) is the bundle's raw GitHub URL on `main`.
  Nothing of ours compiles a bundle except `probe`, so run it after any bundler change.
- Libraries must not `#include` other libraries, and must not contain triple-quoted strings (the per-line marker would corrupt them).
  The bundler refuses both.
- **Groovy is formatted** by `npm-groovy-lint --format` through `treefmt` (`.config/groovylintrc.yaml` is its rule set), libraries and forked drivers included; only `*.bundled.groovy` is excluded, because it is regenerated from the formatted sources.
  After a format pass that touches a library or a driver source, run `just hubitat bundle` and commit the bundle with it, or `check` fails.
  CodeNarc cannot parse `#include` lines, so a driver source always carries one `NglParseError` in lint output; it is noise, and `--failon none` keeps it from failing the formatter.
  The formatter has one known-bad fixer (`SpaceAroundOperator`, which once rewrote `!=` as `! =`); it is disabled in the rc file — do not re-enable it without re-running `probe`.

## The Python package

`hubitat/` is a uv workspace member **without a build system** (`uv init --bare`): uv resolves and syncs its dependencies but never builds or installs it, which is what lets this directory be the package instead of `src/hubitat/`.
It is found via the working directory, so every invocation runs at the repo root:

```sh
uv run --package hubitat -m hubitat <bundle|check|push|probe|bump> …   # at the root
uv run --directory <repo> --package hubitat -m hubitat …                # from anywhere
uv run --package hubitat python -m pytest hubitat/tests                 # tests
```

The `just hubitat …` recipes are exactly these commands and carry no logic.

- Dependencies live in `hubitat/pyproject.toml` (`httpx`, `typer`, `pydantic`; `pytest` in its `dev` group).
  The root `pyproject.toml` names the member under `[tool.uv.workspace]` and nothing else; one `uv.lock` covers both.
- **No coupling with `src/homelab/`** in either direction — no imports, no shared types, no entry in the root's `[project.scripts]` or dependency groups.
- `cli.py` stays thin: it parses arguments, calls a module, prints, exits.
  Logic lives in `bundle.py`, `manifest.py`, `hub.py`, `push.py`, `bump.py`, and every piece that does not need a hub has a test.
- Modules locate data through `hubitat.ROOT` / `LIBRARIES` / `DRIVERS`, read at call time (not imported as names) so the `tree` fixture can point them at a miniature tree.
- `treefmt` runs `ruff-check`/`ruff-format` on every `.py` here with the repo's configuration; nothing to configure in this directory.

## Reaching the hub: `push` and `probe`

Hub access is configured only through `secretspec` (declared in the root `secretspec.toml`): `HUBITAT_URL` (required) and `HUBITAT_USERNAME`/`HUBITAT_PASSWORD` (optional, used only when the hub reports security enabled — detected per run, never assumed).
`just hubitat push` / `probe` wrap the command in `secretspec run`; the tool refuses to start without the URL and never prints credentials.
The driver endpoints are the ones the Hubitat Package Manager uses (`/hub2/userDeviceTypes`, `/driver/ajax/code`, `/driver/save`, `/driver/ajax/update`, `/driver/editor/deleteJson/<id>`); its Groovy source is their only documentation.
There is no API key for these admin endpoints: the hub's Maker API tokens cover device commands only, so with hub security enabled the only option is the login form, which is what `hub.py` does.

- `push [DRIVER…] [--dry-run]` first plans the libraries those drivers include (Libraries Code, same rules), then the drivers, each resolved by `(name, namespace)` from the hub's user code list, **namespace `rbn` only** — a same-named driver in `kkossev` or `InovelliUSA` is never touched.
  Absent → create from the source; present → read the hub's source and `version`, skip as `unchanged` when equal, otherwise update with that just-read `version`.
  Re-running is therefore a no-op; `--dry-run` performs the reads and prints the decision.
  The hub compiles the driver on save against the libraries just pushed, so a library change followed by `push` is also its compile check.
- `probe` compiles the **bundled** form: it generates an include-all driver (`rbn include-all probe`) in a temp directory, bundles it through the real bundler, pushes that bundle, and deletes it in a `finally` — by the ids it touched, then by name for any earlier run's leftovers.
  A compile error is printed with the hub's text and the `<library>.groovy:<line>` it resolves to through the `#L` markers.
  Nothing is written to the repo.
- `push --libraries [NAME…]` pushes only libraries, against `/hub2/userLibraries`, `/library/ajax/code`, `/library/save`, `/library/ajax/update`, `/library/edit/deleteJson/<id>` (confirmed on firmware 2.4.3.177; note `edit/`, not `editor/`, for delete).
- `push` moves code, not devices: pairing, driver assignment, and Configure stay on the hub.

## HPM manifests

**Every driver directory has a `packageManifest.json`** and `repository.json` at `hubitat/` lists every one of them; both are hand-written and `just hubitat check` refuses the tree otherwise (`manifest.py`): a driver without a manifest, a manifest `version` that differs from the driver's `version()`, anything but exactly one `drivers[]` entry, a namespace other than `rbn`, a `name` that differs from the `definition(name: …)`, a `location` not ending in `/hubitat/drivers/<d>/<d>.bundled.groovy`, a non-UUID id, an index entry whose manifest does not exist, a manifest missing from the index, or an index entry without `category`/`tags`.
HPM installs the bundle at `location` and nothing else — it has no notion of libraries — and its update detection is the manifest `version` string alone, so a release is `just hubitat bump <driver> <version>` (source, manifest, bundle in one step), never a hand edit of one of the three.
Ids (`drivers[].id` and `packages[].id`) are minted once with `uuidgen` and never change; HPM keys installed packages on them.
Code that reached the hub by `push` or Import is unknown to HPM until its Match Up adopts it by name and namespace.

## Naming

- Files, directories, library names, `just` recipes: lowercase, kebab-case only when one word will not do.
  Library names carry **no `lib` suffix** — the directory already says what they are.
  `hubitat/libraries/common.groovy` declares `name: 'common'` and is included as `#include rbn.common`.
- Every library and driver declares `namespace: 'rbn'`.
- **Groovy identifiers stay camelCase.**
  Hubitat lifecycle methods (`parse`, `installed`, `updated`, `configure`, `refresh`, `initialize`), capability commands (`on`, `off`, `setLevel`, `push`, `hold`, …), and the dispatcher's `customParse<Cluster>Cluster` / `standardParse<Cluster>Cluster` / `custom*` hook names are contracts resolved by string, not choices.
  A renamed hook is silently never called.
- Hubitat's documented character set for library `name` includes dashes; it has not yet been exercised here (every current name is one word).
  Verify on the hub before committing the first two-word library.
- Python follows ruff defaults; module names are the verb or noun of what they do (`bundle`, `push`), and the CLI imports them as `bundling`, `pushing` to keep the command names free.

## Dispatch protocol (why a driver stays small)

`common`'s `parse()` calls `standardAndCustomParseCluster()`, which looks up the cluster in `ClustersMap`, builds `"customParse${Name}Cluster"`, and calls it via `respondsTo()` if the driver defines it; otherwise it calls `"standardParse${Name}Cluster"` from whichever library defines it.
A driver therefore implements only the clusters where its device is non-standard.

- **`ClustersMap` is the registry.**
  A cluster absent from it is logged as unknown and never dispatched; a new private cluster (e.g. Inovelli `0xFC31`) must be added there, in `common`, before any handler for it can run.
- `0x0300` (`ColorControl`) is an ordinary registry entry; upstream's two `0x0300` special cases in `parse()` and the missing-handler warning are gone and must not come back.
  Every `standardParse*Cluster` takes the dispatcher's one `descMap` argument, and a multi-attribute read or report reaches it one attribute per call (`common` splits `additionalAttrs`), so a handler never parses an attribute list itself.
- A driver cannot define `parse()` (duplicate method with the library).
- Lifecycle hooks the libraries resolve the same way: `customRefresh`, `customConfigureDevice`, `customInitializeDevice`, `customInitializeVars`, `customInitEvents`, `customAqaraBlackMagic`, `customcheckDriverVersion`, `customParseDefaultCommandResponse`, and the per-library `*InitializeVars` / `*Refresh` handlers named in `initializeVars()` and `refresh()`.

## Emitting Zigbee commands

`sendZigbeeCommands(List<String>)` in `common` is the only emit path: it wraps the whole list in **one** `HubMultiAction` and one `sendHubCommand`, and counts it in `state.stats.txCtr`.
Never call `sendHubCommand` per command — one dispatch per attribute is exactly the pattern that made the upstream Inovelli driver overload the hub.
Build the list, return or pass it, send once.

## Inovelli VZM31-SN: parameters and units

`0xFC31` is Inovelli's private cluster; `ClustersMap` routes it to the driver's `customParseInovelliPrivateCluster()` (an `rbn` addition to `common`'s map).
Attribute reports on it are parameters (attribute id == parameter number); cluster-specific commands on it are scene buttons and LED events.
Scene command `0x00` carries `[button, gesture]` and is decoded through the driver's `SceneButtons` table into one physical button event (raw buttons 1–3 = down, up, config; the map itself is in `README.md`).
Everything else on the cluster is logged at debug and produces no event: LED-effect commands, aux-switch buttons (raw 4–6, sent only with parameter 123 on, which the driver does not expose), and any gesture byte outside 0–6.
The button count and supported values are announced from `customInitEvents()`, which `common` runs on install and on the first parse, `refresh`, `configure`, or `updated` after `version()` changes — there is no Initialize command, and `loadAllDefaults` (which also reaches it) clears `state.parameters`, so never use it to re-announce buttons.

- **The device is the source of truth for parameters.**
  `refresh` reads every row of the driver's `Parameters` table into `settings.parameter<N>` and `state.parameters`; `customUpdated()` writes only parameters whose preference differs from the last value the device reported, then reads them back; there is no `customConfigureDevice()`, so `configure` writes nothing on `0xFC31`.
  A parameter that was never read is never written (it is warned about instead) — do not "fix" that by writing table defaults; a working unit's smart-bulb mode and bindings would be reset.
- `device.updateSetting()` only updates a settings row that already exists, and the hub creates rows for a driver's inputs on the first Save Preferences after the driver is selected; until then the driver's writes are silently dropped (verified 2026-10-03: `settings.parameterN` read back `null` immediately after the call, then held the value once the user had saved).
  Hence the README's "Save Preferences once, then refresh" step.
  `/device/fullJson/<id>` does not reflect driver-written settings either; the page does, after a reload.
- The table is keyed by parameter number and generated (rate options from one method), carries only the parameters that are verified, and keeps Inovelli's `parameter<N>` setting names so a device moved between drivers shows the same stored preferences.
- `@Field static` initialisers in a Hubitat script cannot reference other `@Field` constants — shared option maps are static methods (`rateOptions()`, `ledColors()`), which the hub compiles.
- **Units are group bindings**: `bindGroup <id>` binds endpoint 2 to a Zigbee group for `0x0006`/`0x0008`, `unbindGroup <id>` removes them, `readBindings` requests the ZDO binding table (`0x0033`) and `customParseZdoClusters()` parses the `0x8033` reply into the `bindings` attribute, paging by start index.
  Bulb membership comes from Hubitat's Groups and Scenes app with Zigbee group messaging on; its Zigbee group id is the `n` in the group device's DNI `Group_<n>` (verified on the hub with a Get Group Membership query).
  The device acknowledges bind/unbind within a second; the commands wait 3 s and then read the table back, which is the proof — not the acknowledgement.
- Before diagnosing a unit, read the facts: `bindings` (switch half), the Hubitat group's Zigbee messaging toggle (bulb half), `state.parameters` and the `powerSource`/`internalTemp`/`overHeat` attributes.
- Raw commands relayed through `bind(<string>)` go wherever their DNI says, this device or another (a ZDO address request relayed to a Hue bulb was answered); use it for ZDO reads such as neighbour tables (`0x0031`) and binding tables (`0x0033`).
  The hub's Zigbee log socket only shows frames from devices that have a record, so a reply from an unrecorded node is invisible even when it arrives.
- **Orphaned Zigbee device** (joined to the hub's network, no device record — shows as `[Unknown, <nwk>]` in `/hub/zigbee/getChildAndRouteInfo`, never searches for a network, ignores discovery and resets): learn its IEEE by paging a nearby router's neighbour table (ZDO `0x0031`, three entries per `0x8031` page), send it an addressed ZDO management leave (`he raw 0x<nwk> 0 0 0x0034 {00 <ieee LE> 00} {0x0000}`), hold discovery open by polling `GET /hub/searchZigbeeDevices/REGULAR` every 5 s (each call opens a 90 s window), then power-cycle the device.
  It does not leave, but its next power-up announce is accepted and the hub creates the record (generic `Device` driver; set the right one by hand).
  Verified twice on Hue LCB002 bulbs, 2026-10-04; a power cycle without the preceding leave did nothing.

## Old-generation Xiaomi sensors: the `0xFF01` struct and sleepy devices

The MCCGQ11LM and WSDCGQ11LM report battery only inside the Basic-cluster `0xFF01` struct (tag/type/value, the same layout as `0xFCC0:0x00F7`).
`common`'s `standardParseBasicCluster()` routes `0xFF01`/`0xFF02` to `xiaomi`'s `parseXiaomiLegacyStruct()` when it exists, which emits battery from tag `0x01` (millivolts), runs `parseXiaomiClusterTags()`, then offers the tags to the driver's `customParseXiaomiLegacyTags(tags)` — the driver hook, which is where the contact driver reads tag `0x64`.
`0x0403: 'Pressure'` is the second `rbn` addition to `ClustersMap`; the weather driver owns `customParsePressureCluster()`.

- **The struct arrives in two forms, and both paths are deliberate — do not "fix" either.**
  Inside the button-press model report (`0x0005` with `0xFF01` in `additionalAttrs`), `myParseDescriptionAsMap()`'s `01FF42`→`01FF41` rewrite makes the hub hand over hex with the length byte consumed.
  As a report's primary attribute (the periodic check-in), the hub takes `encoding` and `value` from the description's own fields, which the rewrite does not reach, so `value` is characters (`encoding` `42`); `parseXiaomiLegacyStruct()` reads the bytes from `raw` instead, after `<attrId LE> 41 <length>`.
  Verified 2026-12-15 on both devices.
- `decodeXiaomiTags()` length-prefixes only types `0x41`/`0x42`.
  Upstream tested `DataType.isDiscrete()`, which in ZCL also covers boolean, bitmap, and enum, and read the contact tag (`64 10 00`) as an empty string; do not restore it.
- **Sleepy devices** answer nothing while asleep, so their drivers use the activity health check (any message counts; polling would mark a healthy sensor offline) and define `customRefresh()` with only their standard reads, which also keeps `batteryRefresh`'s `0x0001` read out of `refresh`.
  A refresh to a sleeping device is silently unanswered; the "no response received" warning is `ping`'s.
- A driver swap schedules no health check until the first Save Preferences, for the settings-row reason in the VZM31-SN section; the driver's `customInitializeVars()` writes of `healthCheckInterval` `60` and `voltageToPercent` are dropped until then.
- **An uncaught exception in `parse()` discards that run's state changes**: while the boolean-tag fault threw, every struct logged `parentNWK changed from n/a`, because `state.health['parentNWK']` never persisted.
  A warning that repeats as if state never saved is a sign the same handler is throwing.

## Colour lights: the `color` library and the LM052

`color` is upstream's `ctLib` and `rgbLib` merged.
`setColorTemperature()` sends the real Move to Color Temperature command (`0x0A`) in mireds, clamped to the `0x400B`/`0x400C` range read on `configure`; `setColor()` sends Move to Hue and Saturation (`0x06`); X/Y reports are parsed but X/Y is never sent.

- **`state.cmds` is shared with `level` on purpose**: a colour and a level sent together leave as one dispatch.
  Inside that dispatch every level and colour command carries an explicit 200 ms delay (`zigbee.command(cluster, cmd, [:], 200, …)`, with Move to Level built by hand), because `zigbee.setLevel()` and `zigbee.command()` without a delay append 2 s after each command and the colour visibly lagged the level.
- **Colour mode is inferred, then read back.**
  `setColor`/`setColorTemperature` set `colorMode` from the command at once and queue a `0x0300:0x0008` read behind it, because a device may refuse to report colour mode: the LM052 holds seven reporting entries and answers the eighth with `0x89` Insufficient Space, and turning X/Y reporting off (maximum `0xFFFF`) frees no entry.
  Do not drop X/Y reporting to make room; it buys nothing.
- **`probe` and `push` do not catch a missing `zigbee.*` overload.**
  Groovy resolves those calls at run time, so `zigbee.levelConfig(1, 300, 1)` compiled and then threw `MissingMethodException` on the first `configure`; reporting goes through `zigbee.configureReporting()` only.
- A colour-temperature report of 0 mireds (the LM052 sends one after a power cut) is ignored, not converted.
- Upstream's commented-out `startLevelChange`/`stopLevelChange` and its varargs `min`/`max` helpers were dropped and must not be re-added; `List.min()`/`max()` replace the helpers.

## Platform limits

- A method larger than ~64 KB fails to compile ("Method too large").
  Keep `switch` blocks small; split parsers by cluster.
- Public attribute, command, and preference names are permanent once a device has used them — renaming breaks paired devices and scheduled jobs.
- Every driver source carries single-line `static String version() { "…" }` and `static String timeStamp() {"…"}` lines and one `definition(` call; `manifest.py` parses identity from them and `bump` rewrites them, both refusing anything else.

## Provenance and upstream sync

Every forked file keeps its upstream Apache-2.0 header verbatim and carries, directly under it, `Forked from https://github.com/kkossev/Hubitat (<path>) at commit <sha>.` plus a `Modified for the rbn namespace:` line.
`README.md` lists them all.

To pull an upstream fix: diff `Libraries/<upstreamName>.groovy` in `kkossev/Hubitat` between the sha in the provenance line and upstream HEAD — upstream against upstream, so the diff is unaffected by the formatting applied here — apply the hunks by hand to `hubitat/libraries/<name>.groovy`, let `nix fmt` reformat the result, update the sha in the provenance line and the README row, re-bundle, `probe`, and re-verify on a device.
Never diff the local file against upstream directly; the formatter's changes drown the real ones.
Mapping: `commonLib→common`, `onOffLib→switch`, `xiaomiLib→xiaomi`, `buttonLib→button`, `batteryLib→battery`, `levelLib→level`, `energyLib→meter`, `reportingLib→reporting`, `ctLib`+`rgbLib→color` (diff both upstream files).

Do not create a `vendor/` directory or keep unmodified upstream copies for reference; the provenance sha plus the upstream repo is the reference.

## What was stripped from upstream — do not re-add by reflex

The Tuya path is gone from the shared libraries.
If a future device speaks Tuya `0xEF00`, that is a deliberate re-introduction, not a fix.

`common`: `isTuyaE00xCluster()`, `otherTuyaOddities()` and their call in `parse()`; the `CLUSTER_TUYA` / `SETDATA` / `SETTIME` / `TUYA_*` / `DP_TYPE_*` getters; `syncTuyaDateTime()`, `standardParseTuyaCluster()`, `standardProcessTuyaDP()`, `getTuyaAttributeValue()`, `getTuyaCommand()`, `sendTuyaCommand()`, `getZclSeqNo()`, `getPACKET_ID()`, `tuyaTest()` and its `_DEBUG` command declaration, `tuyaBlackMagic()`, `queryAllTuyaDP()`, `isTuya()`, `updateTuyaVersion()`; the `CLUSTER_TUYA` branch in `parseDefaultCommandResponse()`; the `isTuya()` block in `configure()`; the `updateTuyaVersion()` calls in `initialize()` and `checkDriverVersion()`; the `0xEF00: 'Tuya'` entry in `ClustersMap`.
`switch`: the `sendTuyaParameter` branches in `on()` / `off()`.
`battery`: the `isTuya()` branch in the percentage handler, `tuyaToBatteryLevel()`, `handleTuyaBatteryLevel()`.

Everything Aqara/Xiaomi (`aqaraBlackMagic()`, `updateAqaraVersion()`, `isAqara()`, all of `xiaomi`) is intentionally kept.

The LM052 driver's do-not-disturb is Tuya's manufacturer-specific command `0xFA` on `0x0300`, sent with `zigbee.command`; it is deliberate and is not a re-introduction of the `0xEF00` path.
The strip's `0xEF00` frames, if any, still log as an unknown cluster.

## Verifying on the hub

Hubitat compiles a library only when a driver that includes it is saved, so `just hubitat push` is the compile check for each driver and its libraries as sourced, and `just hubitat probe` for the whole library set as bundled.
Validation status is recorded in `README.md`.
Runtime behaviour on a paired device is a separate change from compile verification; do not claim the former from the latter.
