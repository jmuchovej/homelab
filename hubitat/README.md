# hubitat

Groovy libraries and device drivers for the Hubitat Elevation hub, all in the `rbn` namespace, and the small Python tool that bundles, checks, and pushes them.
The libraries are a fork of Krassimir Kossev's [`kkossev/Hubitat`](https://github.com/kkossev/Hubitat) with the Tuya code path removed; drivers are authored here against them.

## How a driver reaches the hub

A driver's source (`drivers/<driver>/<driver>.groovy`) uses `#include rbn.<name>` lines, which the hub resolves against the libraries installed in its Libraries Code.
There are two paths to a hub:

- **Your own hub:** `just hubitat push` creates or updates the libraries the driver includes and then the driver source itself, over the hub's own HTTP API (the one the Hubitat Package Manager uses), skipping anything already identical.
- **Any hub, including other people's:** the Import button and HPM fetch one file and cannot install libraries, so the source is also expanded into `drivers/<driver>/<driver>.bundled.groovy` with each library's code inlined (comments stripped, every line pointing back at its source line, licence notices kept).
  That bundle's raw GitHub URL on `main` is each driver's `importUrl` (Drivers Code → Import) and, once packaged, its HPM manifest `location`; the URL is only valid once the commit is pushed.
  **The bundle is generated and committed; never edit it by hand.**

`bundles/` holds Hubitat _Bundle_ zips (for example the Hubitat Package Manager installer) and is unrelated to the generated `*.bundled.groovy` files.

## Installing with HPM

Every driver directory carries a `packageManifest.json`, and `repository.json` at the top of this tree indexes them all.
The Hubitat Package Manager has two ways in:

- **One package:** Install → From a URL, with the manifest's raw URL, e.g. `https://raw.githubusercontent.com/jmuchovej/homelab/main/hubitat/drivers/inovelli-vzm31-sn/packageManifest.json`.
- **Everything here:** Package Manager Settings → Add a custom repository, with `https://raw.githubusercontent.com/jmuchovej/homelab/main/hubitat/repository.json`.
  Install → From a Repository then lists each package as `<name> by John Muchovej`.

Code that reached the hub by hand (Drivers Code → Import, or `just hubitat push`) is invisible to HPM until Package Manager Settings → Match Up adopts it by name and namespace; run Match Up before adding the repository, or HPM offers to install a duplicate.
HPM installs the bundle and nothing else; it has no notion of libraries.
It detects updates by comparing the manifest's `version` string with the one it installed, so a release is always `just hubitat bump <driver> <version>`, which moves `version()`, the manifest, and the bundle together, and `just hubitat check` refuses any drift between them.

## Switch-plus-bulbs units (Inovelli VZM31-SN)

A dimmer in front of one or more smart bulbs (Hue, Trådfri) is run as one unit: the paddle drives the bulbs over a Zigbee group binding, which lives on the switch and the bulbs and keeps working while the hub is rebooting or offline.

1. **Select the driver, Save Preferences once with everything blank, then press `refresh`.** `Inovelli Dimmer (Blue, VZM31-SN)` reads every parameter it knows from the device into the matching preference. The blank save creates the preference rows on the hub; without it the hub ignores the driver's writes and the page stays empty. The device is the source of truth: Save Preferences writes only parameters you changed (blanks are never written), and `configure` writes none. A preference that was never read is never written, so refresh before changing anything.
2. **Smart Bulb Mode on** (parameter 52), and Switch Mode `dimmer` (258) unless the load is on/off only. In smart-bulb mode the relay stays closed, so the paddle never cuts power to the bulbs and the switch's own `switch`/`level` reflect the paddle, not the load.
3. **Put the bulbs in a Hubitat group with Zigbee group messaging on** (Groups and Scenes). The group device's DNI is `Group_<n>`; `n` is the Zigbee group id. That setting is the one thing that must stay on: turning it off dissolves the bulbs' membership and the unit stops following the paddle while the switch half still looks bound.
   The app sends the Zigbee group-join to its members only when the group is saved, and only to bulbs whose driver speaks groups at that moment, so give every bulb its final driver _before_ adding it. If a bulb was added too early, toggle "Use Zigbee group messaging" off, Done, on, Done to resend. An empty group shows as a plain `Group Dimmer` even with messaging on; that's normal.
4. **`bindGroup <n>`** on the switch. It binds endpoint 2 (the paddle) to the group for on/off and level and then reads the binding table back; the `bindings` attribute and the log list every entry, e.g. `EP2 0x0006 -> group 0x0021`. `readBindings` repeats the read at any time; `unbindGroup <n>` removes exactly those two entries.
5. **Paddle test, then reboot the hub and paddle again.** The bulbs follow both times, and after the hub returns the switch reports the resulting state.

From Home Assistant, control the light through the group device (one multicast moves every bulb together) and read the switch for paddle state, power, and energy. HA-side changes to the bulbs are not mirrored onto the switch; an HA automation can do that if wanted.

**Replacing a bulb:** add the new bulb to the same Hubitat group (the app re-sends membership), then `readBindings` on the switch to confirm the two group entries are still present, and paddle test. The switch side needs nothing else.

### Paddle and config buttons

Every gesture on the paddles and the config button is also a button event, in addition to the paddle's own `switch`/`level` behaviour, so an automation can react to a press without taking control away from the switch.
The driver announces 12 buttons; buttons 1–3 are the device's own numbering, and taps Hubitat has no event for go on extra buttons in the same down, up, config order.

| Gesture        | Down (paddle)        | Up (paddle)          | Config               |
| -------------- | -------------------- | -------------------- | -------------------- |
| 1 tap          | `pushed` 1           | `pushed` 2           | `pushed` 3           |
| 2 taps         | `doubleTapped` 1     | `doubleTapped` 2     | `doubleTapped` 3     |
| hold / let go  | `held` 1, `released` 1 | `held` 2, `released` 2 | `held` 3, `released` 3 |
| 3 taps         | `pushed` 4           | `pushed` 5           | `pushed` 6           |
| 4 taps         | `pushed` 7           | `pushed` 8           | `pushed` 9           |
| 5 taps         | `pushed` 10          | `pushed` 11          | `pushed` 12          |

- **Single taps are late by the button-press delay**, parameter 50 (default 500 ms): the switch waits that long for a further tap before it reports a single one.
  Setting parameter 50 to `0 ms` makes single taps immediate and turns multi-taps off.
- **Scene frames reach the hub only through a binding.** `configure` and `bindGroup` bind endpoint 2's `0xFC31` to the hub; check for an `EP2 0xFC31 -> <hub>` entry in `bindings` if a switch sends no button events.
- After the driver version changes, the button count is announced on the device's first `refresh`, Configure, Save Preferences, or report.
- Aux-switch buttons (parameter 123) and LED effects are not mapped and are logged at debug only.
- **In Home Assistant** (Hubitat integration over Maker API) every switch has 12 `event.<device>_button_<n>` entities, and `pushed`, `doubleTapped`, and `held` also fire `hubitat_event` with `attribute` `pushed`, `double_tapped`, `held` and `value` the button number.
  `released` does not fire `hubitat_event` — the integration only re-fires pushed, held, and double-tapped — so trigger on the button's event entity (`event_type: released`) instead.
  Maker API subscribes to a device's attributes when the app is saved, so after a driver first gains buttons, open the Maker API app and press Done, or no button event leaves the hub.

## Old-generation Xiaomi sensors (Aqara MCCGQ11LM, WSDCGQ11LM)

`Aqara Door and Window Sensor (MCCGQ11LM)` (`lumi.sensor_magnet.aq2`) and `Aqara Temperature and Humidity Sensor (WSDCGQ11LM)` (`lumi.weather`) are sleepy end devices.
They take no configuration, answer reads only while awake, and check in roughly every 50 minutes with the Xiaomi `0xFF01` struct, which carries the battery voltage.

1. **Select the driver, set Healthcheck Interval to Every 1 Hour, and Save Preferences.** A driver swap creates no preference rows, so no health check is scheduled until this one save; the log line `scheduling health check every 60 minutes by Activity check method` is the proof.
2. **Press the sensor's button.** It wakes the sensor, which sends its model report with the struct inside; `batteryVoltage` and `battery` appear then. Before the first press or check-in there is no battery value from this driver.

- **Battery** arrives with every check-in and every button press, nothing in between.
- **`refresh`** is answered only while the sensor is awake: press its button, then Refresh within a second or two. A refresh to a sleeping sensor goes unanswered with nothing in the log; the "no response received (sleepy device or offline?)" warning follows Ping, not Refresh.
- **`configure`** sends nothing; the log says "no commands defined".
- **Health** uses the activity check: any message counts, and `healthStatus` turns `offline` after three missed checks, three to four hours after the last message. Do not switch the method to polling; a sleeping sensor never answers a poll.
- **Contact** comes from the On/Off cluster as each door event happens; the contact value inside the struct corrects a missed event at the next check-in.
- **Pressure** is in hPa. The built-in driver reported kPa, so Home Assistant's unit changes with the swap.
- **Temperature Offset** is added after conversion to the hub's scale. The button alone sends no reading; a reading follows a change or a refresh while awake.
- **Reporting intervals** appear under Advanced Options but are never written to the sensor: the minimum only spaces temperature and humidity events on the hub, and the maximum does nothing.
- **A sensor that has dropped off the network** (absent from the hub's Zigbee routing table) needs a fresh CR2032 and a re-pair: start Zigbee discovery, hold the button about 5 s until it blinks blue three times, then short-press it every 2 s or so for half a minute to keep it awake through the join. It rejoins its existing device record and keeps the driver.

## BTF LM052 LED strip controllers

`BTF LED Strip Controller (LM052)` runs the Tuya `TS0505B` (`_TZB210_tmi0rihb`) RGB+CCT controller: on/off, level, colour as hue and saturation, and colour temperature on the strip's white channels.

1. **Select the driver and Save Preferences once.** The save creates the preference rows; it sends nothing to the strip while do-not-disturb is left blank.
2. **Press `refresh`, then `configure` once.** Configure binds the strip to the hub and sets up reporting for on/off, level, hue, saturation, X/Y, and colour temperature. The log then shows one `zigbee configure reporting error: Insufficient Space` for colour mode: the strip holds seven reporting entries and colour mode is the eighth. That warning is expected.

- **Colour mode** cannot be reported, so the driver sets `colorMode` from the command it sends (`setColor` → `RGB`, `setColorTemperature` → `CT`) and reads the strip's mode back in the same dispatch. A colour change made outside the hub updates hue and saturation from the strip's reports but leaves `colorMode` alone until the next command.
- **Changes from elsewhere** arrive as reports within about a second; a level set through a Hubitat group with Zigbee group messaging is reflected on the strip's page with no refresh. The strip also re-sends every reported value every 5 minutes.
- **Power restore** is not configurable: the strip answers neither the standard `0x4003` attribute nor Tuya's `0x8002`, so the driver has no setting for it. Both strips came back on at their previous level after a mains cycle.
- **Do not disturb** (Tuya: two consecutive switch-ons are needed to light the strip after a power cut) is sent only when the preference changes. The strip cannot report it, so the preference shows the last value this driver sent, not what the strip holds.
- **Rollback** is reselecting the built-in driver on the device page; the strip keeps its pairing.

## Commands

All of these are `uv run --package hubitat -m hubitat <command>` at the repository root; the `just` recipes just save the typing.

| Recipe                             | What it does                                                                                                             |
| ---------------------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| `just hubitat bundle [SOURCE…]`    | Regenerate every `*.bundled.groovy` (or only the given sources).                                                         |
| `just hubitat check`               | Exit non-zero naming any stale bundle or any HPM manifest that disagrees with its driver; writes nothing.                |
| `just hubitat test`                | Run the package's tests offline.                                                                                         |
| `just hubitat push [DRIVER…]`      | Create or update the libraries each driver includes, then the driver sources, on the hub; `--dry-run` only reads.        |
| `just hubitat push --libraries`    | Only `libraries/*.groovy`, against Libraries Code.                                                                       |
| `just hubitat probe`               | Compile every library's bundled form on the hub through a throwaway include-all driver, report, and delete it.           |
| `just hubitat bump DRIVER VERSION` | Set the driver's `version()`/`timeStamp()`, the manifest `version`/`dateReleased` if present, and regenerate the bundle. |

`DRIVER` is the directory name under `drivers/`, e.g. `aqara-cube-t1-pro`.

### Hub access

`push` and `probe` read the hub's address and credentials from the environment, provided by [`secretspec`](https://secretspec.dev) from the root `secretspec.toml`:

| Variable           | Required | Purpose                                                        |
| ------------------ | -------- | -------------------------------------------------------------- |
| `HUBITAT_URL`      | yes      | Base URL of the hub, e.g. `http://10.32.x.y`.                  |
| `HUBITAT_USERNAME` | no       | Only when the hub has security enabled (detected on each run). |
| `HUBITAT_PASSWORD` | no       | Same.                                                          |

`secretspec check --explain --reason '<why>'` shows what is configured without revealing values; the `just` recipes wrap the command in `secretspec run` for you.
On the LAN with hub security off, the `env` provider is enough: `HUBITAT_URL=http://10.32.4.2 SECRETSPEC_PROVIDER=env just hubitat push --dry-run`.
The tool refuses to start without `HUBITAT_URL` and never prints credentials.

## Validation status

Per library, what has actually been observed.
`compile-verified` means the hub compiled it (`just hubitat probe` and a driver save); `runtime-verified` means a paired device ran it and the named behaviour was seen in the log.
Do not read "compiles" as "works".

| Library     | Status           | Device   | Date       |
| ----------- | ---------------- | -------- | ---------- |
| `common`    | runtime-verified | VZM31-SN | 2026-10-02 |
| `switch`    | runtime-verified | VZM31-SN | 2026-10-02 |
| `level`     | runtime-verified | VZM31-SN | 2026-10-02 |
| `meter`     | runtime-verified | VZM31-SN | 2026-10-02 |
| `reporting` | runtime-verified | VZM31-SN | 2026-10-02 |
| `xiaomi`    | runtime-verified | Cube, MCCGQ11LM, WSDCGQ11LM | 2026-10-02, 2026-12-15 |
| `button`    | runtime-verified | Cube, VZM31-SN | 2026-10-02, 2026-12-14 |
| `battery`   | runtime-verified | Cube     | 2026-10-02 |
| `temperature` | runtime-verified | WSDCGQ11LM | 2026-12-15 |
| `humidity`  | runtime-verified | WSDCGQ11LM | 2026-12-15 |
| `color`     | runtime-verified | LM052    | 2026-12-15 |

What the VZM31-SN run exercised: driver swap, `refresh` as a single dispatch of four reads, `on`/`off` from the hub, paddle on/off and hold-to-dim as physical events, power (÷10) and energy (÷100) against the raw hex, and Inovelli's private cluster logged as unknown with no error.
Not exercised: `setLevel` from the hub, because the test switch drives a non-dimmable load; physical level events were seen.
The 0.2.0 unit run (2026-10-03, device 5 with two Hue bulbs in group 33) added: parameters read into preferences and written only on change, `configure` installing the hub reporting bindings and nothing else, `bindGroup`/`readBindings` with the table read back, paddle control of the bulbs with the hub powered off, Home Assistant driving the group with the switch's bar following, and a double-tap arriving as a quiet scene command.
The 0.3.0 scene-button run (2026-12-14, device 51) added: 12 buttons and the four supported values announced before any press, Configure leaving an `EP2 0xFC31` binding to the hub beside the unit's group bindings and writing no parameter, and one physical event per gesture — down 1× `pushed 1`, up 1× `pushed 2`, config 1× `pushed 3`, up 2× `doubleTapped 2`, up hold and let go `held 2` then `released 2`, down 3× `pushed 4`, up 4× `pushed 8`, config 5× `pushed 12` — with no warning or error and the paddle still switching and dimming the bulbs.
What the Cube run exercised, on two paired T1 Pros: pairing onto the driver by fingerprint, Configure as a single dispatch, flip → `pushed`, shake → `doubleTapped`, rotate left → `held`, rotate right → `released`, throw and pick-up as `action` values, `sideUp` tracking, and `battery`/`batteryVoltage` reports parsed from the Xiaomi `0xFCC0` cluster.
The old-generation Xiaomi run (2026-12-14/15, device 61 on the MCCGQ11LM driver, device 28 on the WSDCGQ11LM driver) exercised: the `0xFF01` struct decoded in both arrival forms — inside the button-press model report and as a report's primary attribute, the periodic form — into `batteryVoltage` 3.0 V and `battery` 80 %, with unknown tags at debug and the boolean contact tag matching `contact`; `contact` open and closed from the On/Off cluster as physical events; temperature, humidity, and pressure (raw `0x03E6`, 998 hPa) from the standard clusters with the temperature offset applied in °F and the struct's duplicate readings ignored; `refresh` as one dispatch (one read on the contact sensor, three on the weather sensor) and `configure` sending nothing; the 1-hour activity health check scheduled on Save Preferences, and device 28 turning `offline` about four hours after its last message; on device 61 at a 2-minute interval with the battery out, three missed checks and `offline` 7½ minutes after the save, with no ping or read sent, and `online` again on the first message after the battery went back.
Not observable: a read to a sleeping sensor, which goes unanswered by design, so `refresh` was confirmed only as sent, or as answered within seconds of a button press.
The run found and fixed two decoder faults before release: upstream's TLV reader length-prefixed boolean tags, and the periodic report's struct reaches the driver as characters and is now read from `raw`.
The LM052 run (2026-12-15, devices 36 and 35, both swapped from the built-in driver) exercised: `refresh` as one dispatch whose colour read the strip answers in a single frame, parsed one attribute at a time; `configure` with Success for seven reporting entries and colour mode refused with `0x89`; `setLevel`, `setColor`, and `setColorTemperature` from the device page and from Home Assistant, each one dispatch with the colour-mode read back agreeing with the mode the driver had set, hue within 1 of the request and colour temperature within 15 K (the strip works in whole mireds: 2700 K → 2703 K, 5834 K → 5848 K); a level set through group 52 followed by the strip's report with no refresh; do-not-disturb sent once on enable, nothing on an unchanged save, once on disable, and no `0xEF00` frame; a mains cycle on each strip with unsolicited reports within a second of rejoin; and on device 35 every attribute carrying an event dated after the swap.
The run found and fixed three faults before release: `zigbee.levelConfig()` takes no reporting arguments on Hubitat and threw on the first `configure`; a colour sent with a level went out 2 s after it (the hub's default command delay); and saturation 0 was named Red.
Two observations were left as they are: after a power cut the strip reports its stored hue and saturation while in colour-temperature mode, which updates `color` but not `colorName`; and the first `configure` on device 35, with debug logging off, logged about 120 alternating on/off events in 7 s while the light stayed steady, which did not recur on any later refresh or configure.
A driver is validated only for the behaviour its row's libraries were exercised on; the Inovelli dimmer driver covers `common`, `switch`, `level`, `meter`, `reporting`, `button`, the Aqara Cube driver covers `common`, `switch`, `xiaomi`, `button`, `battery`, the MCCGQ11LM driver covers `common`, `xiaomi`, `battery`, the WSDCGQ11LM driver covers `common`, `xiaomi`, `battery`, `temperature`, `humidity`, and the LM052 driver covers `common`, `switch`, `level`, `color`.

## Attribution

The files below are derived from [`kkossev/Hubitat`](https://github.com/kkossev/Hubitat), © Krassimir Kossev, licensed under the Apache License, Version 2.0.
Each file keeps its original license header and states, directly beneath it, that it has been modified and from which upstream path and commit.
Per Apache-2.0 §4 those in-file notices are the authoritative record; this table is a summary.

| File                                                 | Upstream path                                        | Commit     | Modified                                                   |
| ---------------------------------------------------- | ---------------------------------------------------- | ---------- | ---------------------------------------------------------- |
| `libraries/common.groovy`                            | `Libraries/commonLib.groovy`                         | `0bf47407` | yes — Tuya path removed; identity                          |
| `libraries/switch.groovy`                            | `Libraries/onOffLib.groovy`                          | `0bf47407` | yes — Tuya `0xEF00` switch branch removed; identity        |
| `libraries/battery.groovy`                           | `Libraries/batteryLib.groovy`                        | `0bf47407` | yes — `isTuya()` branch and Tuya helpers removed; identity |
| `libraries/xiaomi.groovy`                            | `Libraries/xiaomiLib.groovy`                         | `0bf47407` | yes — `0xFF01`/`0xFF02` struct decoder; TLV reader length-prefixes only strings; identity |
| `libraries/button.groovy`                            | `Libraries/buttonLib.groovy`                         | `0bf47407` | identity only                                              |
| `libraries/level.groovy`                             | `Libraries/levelLib.groovy`                          | `0bf47407` | identity only                                              |
| `libraries/meter.groovy`                             | `Libraries/energyLib.groovy`                         | `0bf47407` | identity only                                              |
| `libraries/reporting.groovy`                         | `Libraries/reportingLib.groovy`                      | `0bf47407` | identity only                                              |
| `libraries/temperature.groovy`                       | `Libraries/temperatureLib.groovy`                    | `0bf47407` | identity only                                              |
| `libraries/humidity.groovy`                          | `Libraries/humidityLib.groovy`                       | `0bf47407` | identity only                                              |
| `libraries/color.groovy`                             | `Libraries/ctLib.groovy` and `Libraries/rgbLib.groovy` | `0bf47407` | yes — the two merged; real colour-temperature and hue/saturation commands; one attribute per parse call; colour mode set from the command and read back; 200 ms command delays; dead code removed; identity |
| `drivers/aqara-cube-t1-pro/aqara-cube-t1-pro.groovy` | `Drivers/Aqara Cube T1 Pro/Aqara_Cube_T1_Pro.groovy` | `0bf47407` | identity only — includes, namespace, `importUrl`           |

"Identity" means: `namespace` set to `rbn`, `name` set to the file's stem, upstream `importUrl`/`documentationLink` cleared, provenance notice added.
Every file is additionally reformatted by the repository's Groovy formatter (whitespace, quoting, comment indentation); upstream changes are tracked by diffing upstream against itself between the recorded commit and its HEAD, so that formatting does not obscure them.

The Home Assistant bridge app and driver and the Inovelli Zigbee bindings app under `apps/` and `drivers/` are unrelated third-party code kept as-is apart from that same formatting; their authorship is in their own headers.
