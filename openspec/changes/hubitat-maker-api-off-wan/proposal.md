## Why

The hub's Maker API (app 28, used by Home Assistant's Hubitat integration) is reachable from the internet: the `hubitat-outpost` HTTPRoute forwards `/apps/api` on the WAN-facing gateway with authentik deliberately bypassed, so the only lock on every device command is the API's `access_token`.
The one legitimate caller is Home Assistant, which runs in the same cluster and can reach the hub through the existing `hubitat` Service without any public path.
Removing the bypass closes a public surface for free.

## What Changes

- Home Assistant's Hubitat integration is pointed at `http://hubitat.home-automation.svc.cluster.local` instead of `https://hubitat.da.jm0.io`.
  Same app id, same token; only the host changes.
- The `/apps/api` rule is removed from the `hubitat-outpost` HTTPRoute and the `authentik.rbn/skip-paths: /apps/api/*` annotation from the `hubitat` HTTPRoute, so the authentik provider that tofu derives from that annotation no longer carries a skip path either.
- The comment on the gateway's `ClientTrafficPolicy` (escaped-slash handling introduced for Maker API callbacks through the gateway) is updated to say the rationale is historical; the setting itself stays, since changing gateway-wide path normalisation is out of scope.
- **Not changed**: the Maker API app, its token, the hub, the hub → Home Assistant event path (see Follow-ups), the `hubitat` Service and EndpointSlice (already present as the route's backend), the authentik-protected UI path.

## Capabilities

### New Capabilities

- `hubitat-access`: how Home Assistant and the outside world reach the Hubitat hub — the hub's UI through the gateway behind authentik, and the Maker API only from inside the cluster.

### Modified Capabilities

- None.

## Impact

- **Home Assistant**: one field in the Hubitat integration's Configure dialog (host), done in HA's UI.
  The integration is config-flow only, with no YAML import, so the value lives in HA's storage and cannot be put in this repo; the spec records what it must be.
  Entities keep their ids because the integration derives unique ids from the hub id and device ids, which do not change, so automations keep working.
- **Network**: after the change, `https://hubitat.da.jm0.io/apps/api/...` is answered by authentik like every other hub path; from inside the cluster the Maker API answers at the Service name.
  HA runs with `hostNetwork: true` and `ClusterFirstWithHostNet` DNS, so it resolves the Service name and reaches the ClusterIP from the node; no network-policy grant is involved.
- **authentik / tofu**: the hubitat provider loses its `/apps/api/*` skip path; `just tofu::plan` shows exactly that diff and `just tofu::apply` lands it.
- **Repo**: two HTTPRoute edits and one comment.
- **Found while surveying, not touched here**: `kubernetes/apps/home/mikrotik/app/http-route.yaml` (uncommitted work in progress) contains a second HTTPRoute named `hubitat` with hostname `hubitat.${DC_DOMAIN}` and a `/apps/api` rule, apparently copied from the hubitat app.
  If it ships as-is it would duplicate the hub's hostname and re-open the bypass; it needs its name, hostname, and rules replaced before that app is committed.

## Follow-ups

This change was first drafted to also move the hub → HA event path onto a stable LAN name; that half is deferred because its prerequisite does not exist yet.

- **Per-hostname router DNS records.** The router's split-horizon for `<dc-domain>` is one A record with `match_subdomain = true`, and RouterOS 7 does not order overlapping static entries, so no exact record under `<dc-domain>` takes effect.
  Every `envoy-internal` hostname therefore resolves to `envoy-external` today (on 2026-12-12 `tautulli.da.jm0.io` returned 404 by name and 303 when forced to `.1.2`).
  The target shape is one generated record per hostname (for example external-dns with a MikroTik provider) in place of the catch-all.
- **Hub → HA events through `envoy-internal`.** `hacs-hubitat` ≥ v0.12 delivers events to an HA webhook on HA's own URL instead of a separate event server.
  Once internal hostnames resolve, a `/api/webhook` route on `envoy-internal` with a client-CIDR `SecurityPolicy` for the hub keeps events off the WAN gateway, lets Envoy pass the hub's address to HA, and means a later Cilium lockdown only needs HA to admit the gateway.
  Until then the hub posts to `http://<node IP>:<port chosen at start>`, which the integration re-sends to the Maker API on every start.
