## 1. Baseline (hub and Home Assistant, by hand)

- [x] 1.1 (Recorded after the fact; see the Baseline entry in design.md Context.) In Home Assistant, note the Hubitat integration's version and current host, every event setting its Configure dialog shows (event server URL and port, or v0.12's Event URL and "Use the legacy event server"), one Hubitat-backed entity id (for example a dimmer's light entity), and the Maker API's current event URL (`postURL` in `http://<hub>/installedapp/configure/json/28`; `http://10.32.11.1:38543` on 2026-12-12) in a scratch note; verify the note holds all of them before continuing
- [x] 1.2 Confirm the Maker API answers from inside the cluster before anything changes: from the node (HA shares its network) `curl -sS -w '\n%{http_code}\n' 'http://hubitat.home-automation.svc/apps/api/28/devices?access_token=…'` (not `.svc.cluster.local`: the hub 302s any `.local` Host to its IP, which shows as an empty reply) with the token supplied through `secretspec run` or pasted only into the shell; verify it returns the device list JSON

## 2. Repoint Home Assistant (by hand)

- [x] 2.1 In the Hubitat integration's Configure dialog, set host to `http://hubitat.home-automation.svc`, leaving app id and token blank to keep them, and set the event server port to `39501` (the only event port the HA host's firewall admits); Submit reloads the entry; verify it loads without error and HA's log shows `Setting host to http://hubitat.home-automation.svc` followed by `Loaded device list`
- [x] 2.2 Verify function while the public path still exists: toggle one hub device from HA and see it respond; press a paddle on one switch and see the entity update in HA within a second; verify the entity id from 1.1 is unchanged and the hub's `postURL` names an address HA answers on

## 3. Close the public path (repo)

- [x] 3.1 `kubernetes/apps/home-automation/hubitat/app/http-route.yaml`: delete the `/apps/api` rule and its comment from `hubitat-outpost`, and the `authentik.rbn/skip-paths` annotation from `hubitat`; keep the `/outpost.goauthentik.io` rule; verify `check-k8s-schemas` passes with the substitution variables supplied and the app kustomization builds
- [x] 3.2 `kubernetes/apps/network/envoy-gateway/config/client-traffic-policy.yaml`: reword the comment so the escaped-slash setting is described as kept for Traefik-era compatibility, with the Maker API callbacks as its original reason, not a current one; verify no YAML outside the comment changes
- [x] 3.3 Commit as `fix(kubernetes): take the hubitat Maker API off the WAN gateway` with an explicit fileset (the two files); verify `jj diff -r @- --stat` lists only them.
      Push is the user's

## 4. Verify after Flux applies

- [x] 4.1 Wait for `kubectl get kustomization hubitat -n home-automation` to show the pushed revision; verify the live `hubitat-outpost` HTTPRoute has one rule
- [x] 4.2 From outside the cluster, `curl -sS -o /dev/null -D - 'https://hubitat.<dc-domain>/apps/api/28/devices?access_token=…'`; verify the response is authentik's `302` to `id.jm0.io`, not `200` JSON
- [x] 4.3 Repeat 1.2 from inside the cluster; verify the device list still comes back
- [x] 4.4 Repeat 2.2 (command from HA, paddle event into HA); verify both still work with the public path gone
- [x] 4.5 `just tofu::plan` with en's API reachable (every discovered authentik provider depends on both sites' discovery, so `-exclude`-ing en's data sources drops the hubitat provider from the plan too); verify the only diff is the hubitat authentik provider losing `skip_paths`; `just tofu::apply` it; verify the plan afterwards is clean.
      en was unreachable on 2026-12-12, so `tf-hubitat-proxy`'s Unauthenticated Paths were cleared by hand in authentik instead; the plan, once en is back, should show no diff for it (an `"" → null` update is harmless)

## 5. Record

- [x] 5.1 `kubernetes/AGENTS.md`, Networking section: add that an in-cluster consumer of a LAN device reaches it through the device's selectorless Service by `<svc>.<ns>.svc` (a device such as the hub may redirect a `.local` Host), and that the WAN gateway carries no auth bypasses for machine clients; correct the "internal-only hostnames need their own router DNS record" caveat, since such a record never answers while the `<dc-domain>` split-horizon matches subdomains; verify the sentences land in the existing section rather than a new rule file
- [x] 5.2 `tofu/AGENTS.md`, RouterOS provider landmines: RouterOS 7 does not order overlapping static DNS entries, so an exact record beneath a `match_subdomain` entry is not reliably answered; verify it is one bullet and not restated in `kubernetes/AGENTS.md`
- [x] 5.3 Commit as `docs(kubernetes,tofu): record LAN-device access and RouterOS DNS overlap` and `chore(openspec): record hubitat-maker-api-off-wan results`; verify scoped diffs
