## Context

See proposal.md for motivation. What was verified before planning:

- **Routes.** `kubernetes/apps/home-automation/hubitat/app/http-route.yaml` holds two HTTPRoutes: `hubitat-outpost` (not targeted by the SecurityPolicy) with a `/outpost.goauthentik.io` rule for the auth flow and a `/apps/api` rule to the hub, and `hubitat` (ext-auth via `security-policy.yaml`) carrying the `authentik.rbn/*` annotations including `skip-paths: /apps/api/*`.
  The `/apps/api` rule exists because authentik's own `skip_paths` cannot exempt the path under Envoy ext-auth (the outpost 301s encoded slashes before its skip regex runs), as the route comment records.
- **Backend.** The `hubitat` Service (selectorless, `${LAB_PREFIX}.4.2:80` via `endpoint-slice.yaml`) is already what both routes send to.
  Its cluster name is `hubitat.home-automation.svc.cluster.local`, but the hub answers any `Host` ending in `.local` with a `302` to `http://10.32.4.2:80/…` (verified 2026-12-12 with `foo.local`, `hubitat.local`, `x.cluster.local` and the Service FQDN; every other name, the Service's IP and a trailing-dot FQDN got the normal response).
  `hubitat.home-automation.svc` resolves through the cluster search domains HA gets from `ClusterFirstWithHostNet`, and from the HA pod it returned the device list with a 200.
- **Home Assistant** is deployed in `home-automation` with `hostNetwork: true` and `dnsPolicy: ClusterFirstWithHostNet`: it can resolve Service names and reach ClusterIPs from the node, and it is not a pod-network endpoint for Cilium policy purposes.
  The Hubitat integration's host and token live in HA's `.storage`, not in this repo; nothing in `app/config` references the hub.
  There is no YAML path: `async_setup` is a stub and the config flow has no import step; the host is editable in the options flow, and any change reloads the entry.
- **Maker API** on the hub is app 28, labelled "Home Assistant".
  Calls run HA → hub (polling and commands, with `access_token`) and hub → HA (events POSTed to the URL the integration registers); only the first direction uses a route.
- **authentik discovery.** `tofu/kubernetes/main.tofu` reads `authentik.rbn/skip-paths` off HTTPRoutes into the provider's `skip_paths`; removing the annotation makes that `null`.
- **ClientTrafficPolicy** `envoy-external` sets `escapedSlashesAction: KeepUnchanged` and `disableMergeSlashes: true` gateway-wide; its comment attributes this to Maker API `postURL` paths crossing the gateway.
- **Hub → HA as of 2026-12-12.** HACS reports `hacs-hubitat` v0.12.1 installed; HA's `internal_url` and `external_url` are both `https://home.da.jm0.io`.
  The Maker API's `postURL` (from the hub's `/installedapp/configure/json/28`) was `http://10.32.11.1:38543`, and HA's debug log showed the integration's own event server binding a different port at each reload (`Listening on 10.32.11.1:23515` on 2026-12-09); the integration re-sends the URL to the hub at every start.
  The node firewall on the HA host admits only `8123` and `39501` (`modules/services/kubernetes/kubernetes.nix`), so an event server on any other port is unreachable from the hub: HA's history shows no Hubitat events from the reload at 2026-12-11 01:38Z (which left `:38543`) until the fix, and after the host change the server came up on `:34277` and every Hubitat entity froze at the reload time until its port was set back to `39501`.
  v0.12 replaces that server with an HA webhook by default, keeping the old server as an opt-in for installs it considers customized.
- **Baseline, recorded after the fact on 2026-12-12.** Before the change the integration's host was the hub's public hostname, `https://hubitat.<dc-domain>`, which reached the Maker API through the `/apps/api` bypass; app id and token were unchanged by the move.
  Events used the legacy event server with no pinned port (`postURL` above).
  Entity identity held: the light entities for hub devices 38 and 14 carry the same entity ids in HA's history on 2026-12-10 and after the move.
- **Why the event path is not moved here.** Both stable-name options were tried and set aside on 2026-12-12; the proposal's Follow-ups carry the target shape.
  An exact router record under `<dc-domain>` never answers, because the mikrotik module's `dc-vip-split-horizon` A record has `match_subdomain = true` and RouterOS 7 does not order overlapping static entries; the same overlap sends every `envoy-internal` hostname to `envoy-external`.
  A name under `<dc>.internal` resolves, but a LoadBalancer plus a router record per site only to bypass the gateway is the wrong layer once HA is locked down: through a gateway Cilium sees only Envoy, and the hub-only check belongs in an Envoy `SecurityPolicy` on `envoy-internal`.

## Goals / Non-Goals

**Goals:**

- No public route to the Maker API; Home Assistant unaffected in function and entity identity.
- HA reaches the hub by its cluster Service name, not by a public hostname or a raw IP.
- Verified from both sides: the public path answers with authentik, and the cluster path answers with devices.

**Non-Goals:**

- Changing the Maker API token, the hub's security settings, or the hub → HA event path (proposal Follow-ups).
- Re-tuning the gateway's path normalisation (the ClientTrafficPolicy stays; only its comment changes).
- Fixing the stray `hubitat` HTTPRoute inside the uncommitted mikrotik app; it is flagged in the proposal and belongs to that work.

## Decisions

### D1. Home Assistant uses the cluster Service name, not the LAN IP and not an internal gateway route

`http://hubitat.home-automation.svc` is already the route's backend, survives the hub changing address (one EndpointSlice edit), and introduces no new resource.
The name stops at `.svc` because of the hub's `.local` redirect (Context); the trailing-dot FQDN also avoids it, but HTTP clients disagree about trailing dots in `Host`.
Rejected: the raw LAN IP (works, but the user prefers names and it would need updating by hand); a second HTTPRoute on `envoy-internal` for `/apps/api` (keeps a hostname-based path open on the LAN for one in-cluster caller, and internal hostnames do not resolve today); Envoy Gateway `SecurityPolicy.authorization` by client CIDR on the existing bypass (keeps a public path open in order to filter it).

### D2. Remove the bypass rule and the skip-paths annotation together

The rule and the annotation describe the same exemption at two layers; leaving either is a dangling promise.
The authentik side follows automatically through tofu's discovery, so no tofu file changes, only a plan showing one provider diff.

### D3. Order of operations: HA first, then the route

HA is repointed and verified while the public path still works, so a mistake in the HA step is visible before anything is removed.
Only then is the route commit pushed.
Rollback at any point before the push is nothing; after it, reverting the commit restores the bypass.

### D4. The hub → HA event path is left exactly as the integration has it

The host change touches only the HA → hub direction, so the Configure step changes the host field and nothing in the event settings.
The one constraint is the event server port: it must be `39501`, the port the HA host's firewall admits (Context); any other port leaves the hub's POSTs dropped while commands from HA keep working.
Moving events to a stable name waits for internal DNS (proposal Follow-ups).

### D5. Verification is end to end, from both network positions

Public: `curl` the Maker API URL with the real token from outside the cluster and expect authentik's redirect, not JSON.
Cluster: the same call from a pod (or from the node, since HA shares its network) returns the device list.
Function: one command from HA to a hub device and one physical event observed in HA.
Entity identity: an entity id noted before the move is unchanged after it.

## Risks / Trade-offs

- [The host cannot be changed in place] → The current options flow edits the host directly and reloads the entry; unique ids are hub-derived so entities survive either way. Note an entity id before starting so this is checked, not assumed.
- [Saving the options form changes the event path] → It did: the save on 2026-12-12 left the event server on an ephemeral port the firewall drops. Set the port to `39501` in the same submit; the symptom is a dashboard that stops updating while HA's commands still work, and the paddle check in 2.2 is the detector.
- [The token is pasted into a terminal for the curl checks] → Use `secretspec run` with the token held as a secret, or run the check from HA's own log; never commit or log the token. The app id is not sensitive.
- [tofu plan shows more than the one skip-path diff] → Stop and read it; unrelated drift is not this change's to apply.
- [Something else was using the public Maker API path] → The route comment and HA are the only known consumers; the public-path check after removal doubles as the detector, and the revert is one commit.

## Migration Plan

1. Record an HA entity id, the integration's current host and event settings, and the Maker API's current event URL.
2. Change the integration's host to the Service name; reload; verify it polls, controls a device, and that a paddle press still reaches HA.
3. Commit the route edits; user pushes; Flux applies.
4. Verify the public path answers with authentik and the cluster path answers with devices; `just tofu::plan` shows only the skip-path removal; apply it.
5. Rollback: revert the route commit (public path returns); set the integration's host back to the previous value if ever needed.
