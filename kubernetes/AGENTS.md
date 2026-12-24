---
paths:
  - "kubernetes/**"
---

# kubernetes — Flux-managed cluster manifests

GitOps tree for the K3s clusters, one per cluster keyed by full domain (`clusters/da.jm0.io`, `clusters/en.jm0.io`).
A NixOS-managed `FluxInstance` (`modules/services/kubernetes/kubernetes.nix`) syncs this repo per cluster — its sync path is `kubernetes/clusters/${host.dc-domain}/flux`, a dir holding **only** root Flux Kustomizations (`cluster-apps.ks.yaml`, `cluster-config.ks.yaml`) and deliberately no `kustomization.yaml`.
Flux therefore applies every `.yaml` in that tree, subdirectories included, so a patch or any other partial document placed there is applied as an object and fails the whole sync.
`cluster-apps` reconciles `clusters/<domain>/apps`, whose selection fans out to the shared `core/` bundle plus the cluster's own apps.

## Documentation policy

A manifest carries a comment only when it is load-bearing at that exact line:

- an action marker tied to the line ("DELETE this line once ...", "STAGED — not yet in kustomization.yaml, needs X first")
- a constraint a naive edit at that spot would silently violate and that cannot be inferred from the surrounding YAML

Everything else — rationale, architecture, cross-file wiring, operational context — lives in the nearest existing ancestor `AGENTS.md`.
Commenting freely while drafting is fine; the pre-commit sweep (root `AGENTS.md`, "Comments vs AGENTS.md") lifts anything non-load-bearing there.
Deeper directory-local `AGENTS.md` files (like `components/`) are architected deliberately when a directory accrues persistent decision context — never created as a side effect of comment cleanup.

The rare `# yaml-language-server: $schema=…` modelines (see Schemas below) are tooling, not comments — keep them.

## Schemas

Validation comes from [k8s-schemas.home-operations.com](https://k8s-schemas.home-operations.com), wired through **filename globs in `.zed/settings.json`** (`yaml.schemas`) — the content-naming convention means the filename determines the kind, so manifests need no per-file annotation.
The URL derives mechanically from `apiVersion` + `kind`:

| apiVersion shape         | URL                                       |
| ------------------------ | ----------------------------------------- |
| `<group>/<version>`      | `<group>/<lowercase-kind>_<version>.json` |
| `<version>` (core group) | `core/<lowercase-kind>_<version>.json`    |

To search interactively: `https://k8s-schemas.home-operations.com/#q=<query>` (client-side; from a shell, derive the URL from the table and verify with `curl -sI`).

Inline `# yaml-language-server: $schema=…` modelines (per **document**, right after `---`; they override the globs) are used ONLY where the filename can't determine a single kind:

- multi-kind files: `envoy.yaml`, `echo.yaml`, `cilium-bgp.yaml`
- kind-deviant kustomizations: `components/cnpg-import/kustomization.yaml` (a `Component`, not the glob-assumed v1beta1 `Kustomization`)

Nothing else carries schema comments.
(yls accepts both `# yaml-language-server: $schema=…` and the IntelliJ-style `# $schema: …`; an inline `$schema` PROPERTY also works but becomes part of the applied object — unresolved whether kustomize/SSA tolerate it, investigate before adopting.)
Kustomize patch files (`patch-*.yaml`) are partial documents, which the upstream schemas reject for their missing required fields, so they get neither globs nor modelines.
The one exception is `clusters/<domain>/apps/patch-post-build.yaml`, globbed to the local `schemas/flux-kustomization-patch.json`: the upstream Flux `Kustomization` spec, referenced property by property, with nothing required.
A `spec` field Flux adds later is flagged as unknown there until it gets its own line in that file.

Adding a new content-named manifest type = one glob line in `.zed/settings.json` (which is also the single place to update when filenames change, e.g. a kebab-case rename).

## Layout

```
clusters/<domain>/                  per-cluster root (dir name == host.dc-domain, e.g. da.jm0.io)
  flux/
    cluster-apps.ks.yaml            root Flux Kustomization; path → ../apps
  apps/kustomization.yaml           selection: ../../../core + this cluster's app dirs
  apps/patch-post-build.yaml        patched onto every child Flux Kustomization: per-cluster
                                    substitutions + HelmRelease defaults
  config/                           cluster-scoped in-cluster resources (RuntimeClasses, etc.)
                                    + <domain>.sops.yaml — Flux-decrypted per-cluster secrets.
                                    Future: awaits a dedicated flux age key (NixOS-seeded).
core/kustomization.yaml             shared-infra bundle every cluster includes
apps/<group>/                       one directory per namespace (the catalog)
  namespace.yaml
  kustomization.yaml                core namespaces only: namespace.yaml + app ks list
  <app>/
    kustomization.yaml              per-site apps only: namespace-stamped wrapper so the
                                    app is individually selectable per cluster
    <app>.ks.yaml                   Flux Kustomization(s) for the app
    app/                            manifests (kustomization.yaml + resources)
components/                         reusable cross-app building blocks → components/AGENTS.md
```

- Cluster selection is explicit, not directory-scanned.
  `core/kustomization.yaml` lists the shared-infra namespace dirs; each `clusters/<domain>/apps/kustomization.yaml` lists `../../../core` plus this cluster's apps.
  Core namespaces are selected whole (namespace-level, via their `apps/<ns>/kustomization.yaml`); per-site namespaces (`media`, `home-automation`, `local-ai`, `home`, `games`) are selected per-app via `apps/<ns>/<app>/` wrappers, so a namespace can split across clusters.
  An app whose instances differ per cluster has no wrapper: its `<app>-<instance>.ks.yaml` files carry their own `metadata.namespace`, and each cluster lists the ones it has (`apps/home/mikrotik`, one per relay).
  Cross-directory refs (`../../../apps/<ns>/namespace.yaml`) rely on Flux's `LoadRestrictionsNone` — `kubectl kustomize` needs `--load-restrictor LoadRestrictionsNone` to build them locally.
- `external-secrets` is the foundational namespace dir — it holds the ESO / 1Password Connect bootstrap that most apps' `ExternalSecret`s depend on, so nearly everything reaches it through a `dependsOn`.
  Ordering is expressed by those `dependsOn` edges, not by directory naming.
- One concern per Flux Kustomization.
  When an app has a CRD-providing and a CRD-consuming half (operator vs config, controller vs issuers, app vs db), split them into sibling `*.ks.yaml` files linked by `dependsOn` so the CRDs exist before anything instantiates them.
  Current examples: `cert-manager` → `issuers`, `envoy-gateway` → `envoy-config`, `cloudnative-pg` → per-app `*-db`.

## `<app>.ks.yaml` conventions

- `interval: 1h`, `prune: true`, `sourceRef` = the `flux-system` GitRepository, `wait: true` unless there's a reason not to.
- `targetNamespace` set on the ks — omit it only when the tree contains cluster-scoped or explicitly-namespaced resources (then say so; see `envoy-config` for the shape).
- `dependsOn` encodes real ordering: CRD providers, `onepassword-connect` (namespace `external-secrets`) for anything with an `ExternalSecret`, and `envoy-config` (namespace `network`) for anything with an `HTTPRoute`.
- Don't add `postBuild.substituteFrom` for domain vars — the per-cluster `apps/patch-post-build.yaml` injects `${DATACENTER}`/`${DC_DOMAIN}`/`${DOMAIN}`/`${ST_NODE}` into every child's `postBuild.substitute`.
  Apps set `postBuild.substitute` only for their own literals (component parameters).
- **Node names are never written in the shared tree.**
  Pool paths (`warp/k8s/pvcs`, `impulse/syncthing`) are a portable convention and stay literal; the node that owns a pool is not, so it arrives as a per-cluster substitution or lives in `clusters/<domain>/config/`.
  `StorageClass`es are there for exactly this reason — `allowedTopologies` names a host.
  Their `zfs-localpv` chart stays in `core`, since the CSI driver itself is generic.
- Storage classes are named for the **medium**, not the pool: `zfs-ssd` (default) and `zfs-hdd`.
  A pool name is per-cluster; "this workload wants fast storage" is not, so an app that must not land on spinning disk says `zfs-ssd` and stays portable.
- A bare `zfs` class survives as a deprecated alias of `zfs-ssd`.
  Every PVC predating the split has `storageClassName: zfs` in its spec — set explicitly, or written in by the default-class admission controller — and that field is **immutable**.
  Editing the 5 manifests that name it explicitly makes Flux patch an immutable field and stall the app; deleting the class breaks expansion and any PVC recreate.
  Bound volumes are unaffected either way, so the alias just stays until a real migration retires it.
- **All classes are `reclaimPolicy: Delete`, and no PVC carries `prune: disabled`.**
  Deleting a PVC — including Flux pruning one because its manifest left the tree — destroys the ZFS dataset and everything on it.
  The `prune: disabled` guard is applied to CNPG `Cluster`s but to nothing else; there is no volsync (the S3 bucket exists, the deployment does not).
- `cluster-apps` `dependsOn` `cluster-config`.
  A PVC created while no default `StorageClass` exists is stamped `storageClassName: ""` **permanently** and never binds, so the classes must land before any app that claims one.

## Inherited HelmRelease defaults

The per-cluster `apps/patch-post-build.yaml` patches every child Kustomization so its HelmReleases get `install.crds: CreateReplace`, `upgrade.crds: CreateReplace`, and `upgrade.remediation.retries: 2`.
Do not repeat these in app HelmReleases.

## Substitution variables

**Quote any substitute value or `${VAR}` scalar that could parse as a number.**
Flux requires every `postBuild.substitute` value to be a _string_, and YAML types an unquoted scalar before Flux ever sees it — so `LAB_PREFIX: 10.32` is the float `10.32`, every patched child fails the `cluster-apps` dry-run, and all of them are blocked at once.
The schema glob on `patch-post-build.yaml` (see Schemas) types every substitute value as a string, so an editor flags the unquoted form.
Three-or-more-octet values (`10.32.1.51`) are safe by accident; two-octet prefixes are not.
On the consuming side the same rule applies after substitution: an undefined var turns `lbipam.cilium.io/ips: ${LB_PREFIX}.2` into `.2` → the float `0.2`, and `cidr: ${LB_POOL_CIDR}` into null.
Quote both ends and the failure becomes a loud missing-variable error instead of a type error three files away.

**Substitution is single-pass — a `${VAR}` inside a substitute VALUE is never expanded.**
Flux substitutes into the built manifests, then stops; it does not re-scan what it just wrote, and it never expands one `substitute:` entry into another.
So an app ks setting `DB_LB_IP: ${LB_PREFIX}.51` hands the component the literal string, and the failure is silent in the worst way: LB-IPAM cannot parse it, ignores the requested address, and assigns an arbitrary pool one instead — which on 2026-09-18 let a database LB take `.1` out from under the ingress gateway.
Compose in the **manifest**, where every variable is in scope at once (`"${LB_PREFIX}.${DB_LB_OCTET}"`), and pass only the leaf part from the ks.
A `substitute:` value must be a literal.

`${DATACENTER}`, `${DC_DOMAIN}`, `${DOMAIN}` are injected into every app's `postBuild.substitute` by the **per-cluster** `clusters/<domain>/apps/patch-post-build.yaml` — static, hand-written per cluster (the domain differs per cluster, so unlike a single-cluster repo it can't be hardcoded in the manifests).
There is **no `cluster-settings` Secret and no NixOS seeding of it**; the values are plaintext identity, not secrets.
Component parameters (`${APP}`, `${DB_SIZE}`, …) are per-app literals set in the attaching `ks.yaml` — see `components/AGENTS.md`.

## Images & charts

- HelmReleases use `chartRef` → a per-app-named OCIRepository (`home-ops` convention), one per app dir.
- Prefer `ghcr.io/home-operations/*` images; they run rootless — use `securityContext`, never `PUID`/`PGID`.
- Docker Hub images pull through the `gcr` mirror (`mirror.gcr.io`) to dodge anonymous rate limits.

## Secrets

External Secrets Operator + 1Password Connect: `ClusterSecretStore` `onepassword-connect`, vault `Homelab`.
The one secret NixOS seeds out-of-band from sops is the Flux **sops-age** key; with it, Flux decrypts each cluster's `clusters/<domain>/config/op-connect.sops.yaml` to bring up 1Password Connect, after which apps' `ExternalSecrets` (declared in each `app/` dir) resolve from 1Password.

## Networking

- LoadBalancer IPs come from the Cilium LB-IPAM pool `10.69.1.0/24` (excluded from the lab DHCP range in topology.toml — keep it that way), advertised to the MikroTik router as /32s over iBGP (AS 64512).
  Per-app DB LBs live at `10.69.1.5x`.
  The BGP CRs live in `apps/network/cilium/bgp`; Cilium itself (CNI + `bgpControlPlane`) is NixOS-managed.
- Ingress is Envoy Gateway (namespace `network`): `envoy-external` (`10.69.1.1`) is WAN-reachable, `envoy-internal` (`10.69.1.2`) is LAN-only by construction (WAN DNATs only target .1.1).
  Apps choose exposure via their `HTTPRoute`'s `parentRef`.
  Caveat: internal-only hostnames do not resolve to `envoy-internal` today.
  The router's split-horizon entry for `<dc-domain>` matches subdomains and points at .1.1, and an exact router record beneath it is not reliably answered (`tofu/AGENTS.md`, RouterOS landmines), so a per-hostname record is no fix until the split-horizon is replaced by generated per-hostname records.
- The WAN gateway carries no auth bypasses for machine clients: no unauthenticated rule on an `envoy-external` route and no `authentik.rbn/skip-paths` for a caller that lives on the LAN or in the cluster.
  An in-cluster consumer of a LAN device reaches it through the device's selectorless Service as `<svc>.<ns>.svc` (Home Assistant → `http://hubitat.home-automation.svc`).
  Stop at `.svc`: a device may treat a `.local` Host specially (the Hubitat hub 302s any `.local` Host to its IP), which rules out `.svc.cluster.local`.
- TLS terminates at the gateway with a wildcard Let's Encrypt cert (`cert-manager`, DNS-01 via Cloudflare) — apps do not manage certificates.
- The directory endpoint (`apps/auth/ldap`) is a Service this tree owns, not the LDAP outpost's own.
  authentik's outpost controller writes a Service carrying 389, 636, and the metrics port and reconciles it back on drift, so that one cannot be cut down to LDAPS alone.
  `ldap` selects the same pods by `goauthentik.io/outpost-type` and exposes only 636, at `${LB_PREFIX}.3`.
  Every site that runs an LDAP outpost lists it (da through `apps/auth`, en through `apps/auth/remote-cluster`); until tofu deploys that outpost it has no endpoints.
  The outpost terminates TLS itself with a certificate from the repo's root CA, not the gateway's.

## Network policies

`CiliumClusterwideNetworkPolicy` (CCNP) live under `apps/network/cilium/network-policies/` — part of **cilium's definition**, not a standalone app; deployed by the `cilium-network-policies` Flux Kustomization (no `targetNamespace` — the tree is entirely cluster-scoped CCNPs).
Cilium runs in its **`default` enforcement mode** (`policyEnforcementMode` unset in `cilium-values.yaml`): an endpoint is allow-all **until a policy selects it in a given direction**, then flips to **deny-all-except-allowed** for that direction.
A pod therefore locks down the instant it wears its first grant label — lockdown is opt-in, per pod.

**House convention — label grants are `<direction>.rbn/<grant>: allow`.**
This matches the repo's existing `<concern>.rbn/<key>` scheme (`authentik.rbn/*`), **not** biohazard's `home.arpa`.
Label keys are freeform strings Cilium only string-matches; the `.rbn` prefix is ours by convention.
A pod opts in by wearing the label on its **pod template** (the endpoint — not the Deployment/HelmRelease top level).
Grants compose: a pod may wear several.

Mechanics baked into the policies (so you don't re-derive them per app):

- **DNS is folded into every egress grant** (`kube-dns:53`), so a locked-down pod always resolves — there is no separate cluster-wide DNS floor (we deliberately did **not** adopt biohazard's cluster-wide kube-dns egress selector, which is a big-bang lockdown).
  `egress.rbn/dns` is the DNS-_only_ grant (tightest possible egress).
- **Kubelet health probes are unaffected** by ingress lockdown — Cilium's default `allow-localhost=visible` permits host→local-pod.
- **kube-system is deliberately unenforced** — no policy selects it, so the system tier (kube-dns, cilium-operator, metrics) skips policy evaluation entirely.
  Keep it that way until the lockdown below actually arrives.

### There is no such thing as a permissive policy

Given the `default` enforcement mode above, **an allow-all policy is not a no-op — it is strictly worse than no policy.** Selecting an endpoint flips it from _unenforced_ (the datapath skips the policy lookup and structurally cannot drop) to _enforced_, and Cilium expands `fromEntities: cluster` / `fromEndpoints: {}` into **one policy-map entry per identity**, never a wildcard.
Ordinary pod churn rewrites that map, and packets arriving mid-rewrite are dropped as `Policy denied`.
A `kube-system-allow-all` copied from biohazard cost ~1% of all cluster DNS this way (2026-08-02, deleted); the `cnpg-database` NetworkPolicy cost the CNPG operator's `:8000` probes the same way (2026-07-19, still disabled).
Both presented as random intermittent failures, not as policy problems.

Before adding any policy:

1. **Does a pod need this grant today?**
   An unenforced pod already reaches everything — a policy can only ever _restrict_ it.
   "Permissive addition" is a contradiction here.
2. **Is the exemption shipped with the lockdown that requires it?**
   Both in one change, or neither.
   Never add an exemption prophylactically so a future policy "can't strand" an endpoint — it strands that endpoint immediately, and reads as inert to whoever finds it next.
3. **Porting from biohazard?**
   They run cluster-wide default-deny (`netpols/cluster-default-kube-dns.yaml` selects `k8s-app: kube-dns` directly), so their endpoints are enforced regardless and their exemptions are load-bearing.
   Lockdown here is opt-in per pod, so the same file is pure cost.
   Port the lockdown first, or neither.

When an "impossible" intermittent connection failure appears, check this before the network: `cilium-dbg monitor --type drop` while reproducing, then `cilium-dbg endpoint get <id>` for `policy-enabled` and `cilium-dbg bpf policy get <id>` to see whether the allowlist is enumerated.
The identity numbers `monitor` prints are unreliable (low byte zeroed), so `identity get` will 404 on them — trust the IPs.

### Grant registry

Every grant is hand-authored, so this table **is** the catalog — add a row here whenever you add a CCNP to `allow-egress.yaml` / `allow-ingress.yaml` (a new grant = label-selector → allow rule; re-include the `kube-dns:53` block for egress grants).

| Label                  | Direction | Grants                                                                              |
| ---------------------- | --------- | ----------------------------------------------------------------------------------- |
| `egress.rbn/dns`       | egress    | `kube-dns:53` only — self-contained/SQLite apps                                     |
| `egress.rbn/internet`  | egress    | all non-RFC1918 (`0.0.0.0/0` except `10/8`, `172.16/12`, `192.168/16`) + DNS        |
| `egress.rbn/apiserver` | egress    | `kube-apiserver` + `host:6443` (in-cluster controllers) + DNS                       |
| `egress.rbn/lan`       | egress    | lab LAN `10.69.0.0/16` (router/NAS/LAN svcs) + DNS                                  |
| `ingress.rbn/gateway`  | ingress   | Envoy data plane only (`network` ns, `managed-by=envoy-gateway`, `component=proxy`) |
| `ingress.rbn/cluster`  | ingress   | any in-cluster endpoint (Cilium `cluster` entity)                                   |
| `ingress.rbn/world`    | ingress   | public internet (Cilium `world` entity)                                             |

Roll out a first-time lockdown **audit-first**: `cilium endpoint config <id> PolicyAuditMode=Enabled` on the node, watch `hubble observe --verdict AUDIT` for the pod, confirm only the intended flows appear, then disable audit to enforce.
