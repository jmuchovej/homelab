## MODIFIED Requirements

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

## ADDED Requirements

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

- **WHEN** the driver is selected for a dimmer and Initialize is pressed, before any paddle press
- **THEN** the device page shows `numberOfButtons` `12` and the four supported button values, and the capabilities list includes the four button capabilities

### Requirement: The button map is documented

`hubitat/README.md` SHALL give the VZM31-SN button map (buttons 1–12 by paddle and gesture) and SHALL state that a single tap is reported only after the button-press delay set by parameter 50, during which the switch waits for further taps.
`hubitat/AGENTS.md` SHALL state that scene commands are decoded into button events and which `0xFC31` commands remain ignored.

#### Scenario: An operator can write an automation from the README

- **WHEN** an operator reads the README to trigger an automation on an up-paddle double tap
- **THEN** the README names button `2`, event `doubleTapped`, and the parameter 50 delay without the operator reading the driver source
