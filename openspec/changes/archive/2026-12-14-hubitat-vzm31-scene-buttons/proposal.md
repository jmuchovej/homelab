## Why

The ten VZM31-SN dimmers report every paddle gesture to the hub as an Inovelli scene command on `0xFC31`, and the `rbn` driver drops them: `hubitat-vzm31-sn-unit` deferred scene buttons to "the next change", which was never proposed.
Home Assistant therefore cannot react to a paddle press at all — there is no `hubitat_event` to trigger on — so an automation cannot let the switch have the final say over a sensor-driven light, which is the first automation that needs it (the unit on device 51 with the contact sensor on device 61).
The payload format is already known from hardware: archived task 4.8 captured `[02, 03]` for an up double-tap and `[01, 00]` for a down single tap.

## What Changes

- The `Inovelli Dimmer (Blue, VZM31-SN)` driver turns Inovelli scene commands into Hubitat button events, using the device's own numbering: button 1 is the down paddle, 2 the up paddle, 3 the config button.
- Gestures map to Hubitat's native button events on that button: a single tap is `pushed`, a double tap `doubleTapped`, a hold `held`, and its release `released`.
- Triple, quadruple, and quintuple taps, which Hubitat has no native event for, are `pushed` on extra buttons in the same down/up/config order: 4–6 for three taps, 7–9 for four, 10–12 for five.
  The driver announces 12 buttons.
- Scene commands the driver does not map (the aux-switch buttons, unknown gesture codes) and other `0xFC31` commands (LED effects) stay quiet: a debug line, no event, no error.
- **BREAKING** for the spec, not for devices: the requirement that scene commands on `0xFC31` produce no event is replaced.
- **BREAKING** for Home Assistant on three switches (devices 4, 49, 50): their 14 stale button entities, left from Inovelli's driver and its different numbering, are deleted; button numbers from Inovelli's driver do not carry over.
- README and `hubitat/AGENTS.md` document the button map and the gesture latency that the button-press-delay parameter (50) adds to single taps.

## Capabilities

### New Capabilities

- None.

### Modified Capabilities

- `hubitat-drivers`: the VZM31-SN driver requirement changes from "scene commands on `0xFC31` produce no event" to "scene commands on `0xFC31` are button events"; new requirements cover the button map and its documentation.

## Impact

- **Hub-side, all ten dimmers**: a driver update through `push`; no parameter is written.
  Scene commands reach the hub only from a switch whose endpoint 2 private-cluster binding to the hub exists, which `configure` and `bindGroup` already create, so each switch is Configured once and its binding table read back.
- **Home Assistant (Hubitat integration over Maker API)**: every switch gains 12 button event entities and fires `hubitat_event` on each gesture.
  Events travel the hub → HA path that `hubitat-maker-api-off-wan` moves off a raw node address; this change does not depend on it, but automations that rely on paddle events are more robust once it lands.
- **Repo**: the driver includes the existing `rbn.button` library (runtime-verified on the Aqara Cube) and grows one decoding table; README and AGENTS updated; driver bumped to 0.3.0 and released through HPM.
- **Not touched**: LED effects and notifications, the aux-switch scene buttons (raw buttons 4–6, parameter 123), parameters, group bindings, and the Home Assistant automations themselves.
