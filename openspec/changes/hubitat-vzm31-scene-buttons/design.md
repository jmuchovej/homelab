## Context

See proposal.md for why.
The relevant current state:

- **The parser already isolates scene traffic.** `customParseInovelliPrivateCluster()` returns early for every cluster-specific `0xFC31` command with the debug line archived task 4.8 captured: `command 0x00 data=[02, 03]` (up double-tap) and `data=[01, 00]` (down single tap).
  Scene events are command `0x00` with a two-byte payload `[button, gesture]`.
- **The byte meanings** are those of zigpy's Inovelli quirk and Inovelli's own Hubitat driver, which agree: button `1` down paddle, `2` up paddle, `3` config, `4`–`6` the same three on an aux switch; gesture `0` single tap, `1` release, `2` hold, `3`–`6` two to five taps.
- **Inovelli's driver numbers buttons differently**: up gestures are `pushed` 1–7, down gestures `held` 1–7 (a down single tap is `held 1`), config `pushed` 8–14, aux 15–28, and it never sends `doubleTapped` or `released`.
  Three switches (devices 4, 49, 50) ran it long enough for Home Assistant to create 14 button entities each, now `unavailable`.
- **Scene frames only reach the hub through a binding**: `configure` and `bindGroup` bind endpoint 2's `0xFC31` to the hub (`hubReportingCommands()`); a switch without that binding sends no scene frames at all (archived task 4.8, first attempt).
- **`rbn.button`** (runtime-verified on the Aqara Cube) provides `sendButtonEvent(number, state, isDigital)`, the digital `push`/`doubleTap`/`hold`/`release` commands, `sendNumberOfButtonsEvent()` and `sendSupportedButtonValuesEvent()`, and declares `PushableButton` and `Momentary`; it leaves the other three button capabilities for the driver to declare.
  The Cube driver announces its buttons from `customInitEvents()`.

## Goals / Non-Goals

**Goals:**

- Every paddle and config gesture the device reports produces exactly one button event whose number and name an automation can be written against without reading the driver.
- Decoding lives in one table, so a missing or wrong mapping is a one-line fix.

**Non-Goals:**

- Aux-switch buttons (raw `4`–`6`): Inovelli sends them only with parameter 123 (aux scenes) on, which the driver neither exposes nor reads; if one arrives it falls through to the quiet path.
- Reproducing Inovelli's numbering, or keeping Home Assistant's existing button entities on devices 4, 49, 50.
- Suppressing the paddle's own `switch`/`level` behaviour: scene events are additional reports, and the unit's bulbs still follow the paddle through the group binding.

## Decisions

### D1. Button numbers are the device's own: 1 down, 2 up, 3 config

The raw button byte is the Hubitat button number, so the number in the debug log, in zigpy, and in Home Assistant are the same.
Rejected: Inovelli's layout, which encodes the paddle in the event name (`held` for any down gesture) and so makes "was down tapped" and "was down held" indistinguishable by name; it would only matter for automations written against Inovelli's driver, and none survive here.

### D2. Native gestures use native events; multi-taps use extra buttons

Single, double, hold, and release map onto `pushed`, `doubleTapped`, `held`, `released` on buttons 1–3.
Hubitat has no event for three or more taps, so taps 3–5 are `pushed` on button `paddle + 3 × (taps − 2)`: 4–6, 7–9, 10–12.
The formula keeps the paddle in the same position within each group of three, so "up" is always 2, 5, 8, 11.
Rejected: a separate `tapCount` attribute — Home Assistant's Hubitat integration fires `hubitat_event` only for button events, so an attribute would need a template trigger per switch.
Rejected: logging multi-taps without an event — they are free inputs on every switch, and the user asked for them.

### D3. Decoding is a static table keyed by the two bytes

A `@Field static final Map` from `"<button><gesture>"` hex (for example `'0203'`) to `[button, event]`, built by a static method as the parameter table's option maps are, since `@Field` initialisers cannot reference each other.
The parser looks the key up; a miss goes to the existing debug line.
Rejected: arithmetic decoding — the formula in D2 is simple, but a table makes every supported gesture visible in one place and makes "unknown" the absence of a row rather than a range check.

### D4. Reuse `rbn.button` rather than calling `sendEvent` directly

`sendButtonEvent(n, name, false)` produces the event shape the Cube already validated (`isStateChange: true`, `type: physical`, `data.buttonNumber`).
The driver declares `DoubleTapableButton`, `HoldableButton`, and `ReleasableButton` itself, and announces 12 buttons and the four values from `customInitEvents()`, the Cube's pattern.
`Momentary` arrives with the library and its no-argument `push()` logs a warning rather than acting; that is accepted rather than forking the library for one capability.

## Risks / Trade-offs

- [Home Assistant's Hubitat integration may not map `doubleTapped` or `released` to `hubitat_event` types] → Verified on the hub's first switch before rollout (tasks 3.1); if one is missing, record it in the README and keep the event, since Hubitat automations still see it.
- [Single taps are delayed by parameter 50 (default 500 ms) while the switch waits for more taps] → Documented in the README; a unit that wants instant single taps sets parameter 50 to 0 and gives up multi-taps.
- [`Momentary` makes Home Assistant offer a push action on each switch that does nothing useful] → Accepted (D4); revisit only if it confuses an automation.
- [A switch that was never Configured on the `rbn` driver sends no scene frames] → Rollout Configures every switch and reads its binding table back before testing a press.
- [Deleting the stale entities on devices 4, 49, 50 breaks any automation that still references them] → Those entities are `unavailable` today, so any such automation is already broken; the deletion happens before the new entities appear so their IDs do not collide with `_2` suffixes.

## Migration Plan

1. Release the driver (0.3.0) and push it; all ten switches already run the `rbn` driver, so the update applies on save.
2. Validate on device 51: Initialize, Configure, binding read-back, every gesture in the spec.
3. In Home Assistant, delete the stale button entities on devices 4, 49, 50, then reload the Hubitat integration and confirm 12 button entities and `hubitat_event` on device 51.
4. Configure the remaining nine switches one at a time, with a read-back and one up-tap each.

Rollback: re-push 0.2.0 (`jj` history of the driver), which returns to quiet scene commands; Home Assistant's new button entities become `unavailable` and can be deleted.
