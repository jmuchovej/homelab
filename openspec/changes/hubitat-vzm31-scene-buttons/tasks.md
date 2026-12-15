## 1. Driver

- [x] 1.1 In `hubitat/drivers/inovelli-vzm31-sn/inovelli-vzm31-sn.groovy`, add `#include rbn.button`, declare `DoubleTapableButton`, `HoldableButton`, and `ReleasableButton`, and add `customInitEvents()` sending `numberOfButtons` `12` and supported values `pushed`, `doubleTapped`, `held`, `released` (design D4); verify `just hubitat push inovelli-vzm31-sn --dry-run` plans the `button` library and the driver, then `just hubitat push inovelli-vzm31-sn` compiles on the hub
- [x] 1.2 Add the scene table (design D3): a static method building the map from `"<button><gesture>"` hex to `[button, event]` for buttons `01`–`03` and gestures `00`–`06` per design D2, and in `customParseInovelliPrivateCluster()` decode command `00` with a two-byte payload through it into `sendButtonEvent(n, event, false)`, leaving every miss and every other command on the existing debug line (reworded to name scene misses and LED events); verify by reading the table against the spec's six gesture scenarios and by `just hubitat push inovelli-vzm31-sn` compiling
- [x] 1.3 Update the driver header (description and changelog line) and run `just hubitat bump inovelli-vzm31-sn 0.3.0`; verify `just hubitat check` exits zero, the bundle is regenerated, and `just hubitat probe` compiles the bundled form
- [x] 1.4 Document per the spec's documentation requirement: in `hubitat/README.md`'s VZM31-SN section add the 12-button map and the parameter 50 single-tap delay; in `hubitat/AGENTS.md`'s "Inovelli VZM31-SN" section replace "logged at debug and dropped until a driver implements them" with the scene decoding and what stays ignored; verify `rg -n 'not implemented|dropped until' hubitat/AGENTS.md hubitat/README.md hubitat/drivers/inovelli-vzm31-sn/inovelli-vzm31-sn.groovy` finds no stale claim and the new text names devices by id only

## 2. Hub validation on device 51

- [x] 2.1 On device 51, press `refresh` (the driver has no Initialize command; `loadAllDefaults` would clear `state.parameters`); verify the device page shows `numberOfButtons` `12`, the four supported values, and the four button capabilities (spec: buttons are known before the first press)
- [x] 2.2 Press Configure, then `readBindings`; verify the `bindings` attribute contains an endpoint 2 `0xFC31` binding to the hub and its group bindings are unchanged, and that the log shows no parameter write
- [x] 2.3 With debug logging on, perform each gesture once — down 1×, up 1×, config 1×, up 2×, up hold and release, down 3×, up 4×, config 5× — and record each event from the device's Events tab; verify they are `pushed 1`, `pushed 2`, `pushed 3`, `doubleTapped 2`, `held 2` then `released 2`, `pushed 4`, `pushed 8`, `pushed 12`, all `type: physical`, one event per gesture, and no `warn` or `error` line in the log
- [x] 2.4 Verify the unit still behaves as before: the paddle still turns the bulbs on and off and dims them, and `switch`/`level` events still follow the paddle
- [x] 2.5 Record the run in `hubitat/README.md`'s validation section: `button` runtime-verified on a VZM31-SN with the date, and the gestures exercised; verify the row and the "driver covers" sentence both name `button` for the Inovelli driver

## 3. Home Assistant

- [x] 3.1 In Home Assistant, delete the stale button event entities on devices 4, 49, and 50 that the new driver does not reuse: the integration re-adopts `button_1`–`button_12` for the new numbering, so only `button_13` and `button_14` (left from Inovelli's driver, `unavailable`) are deleted; verify each of those three switches has exactly 12 `event.*_button_*` entities and none is `unavailable`
- [x] 3.2 Reload the Hubitat integration; verify device 51 now has 12 button event entities, and in Developer Tools → Events, listening to `hubitat_event`, that an up 1× and an up 2× on device 51 arrive with button `2` and the event names for `pushed` and `doubleTapped`; record the event names Home Assistant uses for all four Hubitat events, and if one is not forwarded, note it in the README (design risk)

## 4. Rollout to the other nine switches

- [ ] 4.1 For each of devices 2, 3, 4, 5, 6, 7, 49, 50, 53: press `refresh` and Configure, run `readBindings`, and tap up once; verify the endpoint 2 `0xFC31` hub binding is present, existing group bindings are unchanged, and one `pushed 2` event appears
- [ ] 4.2 Reload the Hubitat integration in Home Assistant; verify every switch shows 12 button event entities and none of them carries a `_2` suffix

## Workflow follow-up

- Rewrite the automation for the unit on device 51 and the contact sensor on device 61 on `hubitat_event` triggers (Home Assistant UI, not this repo).
- Archive the change once the review requirements are satisfied, and verify the main `hubitat-drivers` spec reads as the delta specifies.
