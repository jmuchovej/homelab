---
paths:
  - "bootstrap/**"
---

# bootstrap/ — from nothing to the normal management tool

Everything that takes a target from bare metal or factory state to the point where its everyday tool takes over lives here, one directory per target.
Nothing bootstrap-related lives under `modules/`, `mikrotik/`, or `src/`.
The normative statement of that split is the `repo-layout` capability's lifecycle-phase requirement; this file keeps the narrative and the table.

A directory here takes whatever form fits its target — a script, a justfile, Nix, or OpenTofu where the target has an API.
`mikrotik/` stays imperative on purpose: first-boot authenticates as the factory admin before any API user exists, so expressing it in OpenTofu would mean `local-exec` provisioners.
At most one OpenTofu root module exists here, shared by every target that needs one, because `import`, `moved` and `backend` are root-only constructs.

| Directory     | What it holds                                                                                                                                                                                                            | Hands off to             |
| ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------ |
| `nix/`        | installer-ISO host (`iso.nix`) and `justfile` (ISO build/sync, `facter`, `install`)                                                                                                                                      | `deploy` / `nh`          |
| `kubernetes/` | seed manifests, their `schemas/` and build check (`checks.nix`), the Talos overlay, `charts.json`, and the Talos render (`talos-seeds.nix`), read by `<rbn/services/kubernetes>` and `<rbn/system/virtualization/talos>` | Flux                     |
| `mikrotik/`   | RouterOS first-boot script (`rbn-bootstrap.rsc`) and `justfile`                                                                                                                                                          | OpenTofu                 |
| `talos/`      | machine-config patch, its `schemas/`, the nocloud image pin (`image.json`), and its build check (`checks.nix`), read by `<rbn/system/virtualization/talos>`                                                              | Flux inside the guest    |
| `cloudflare/` | placeholders only — the R2 state bucket and the scoped API token the `tofu/` root consumes                                                                                                                               | OpenTofu (not yet built) |

Entry point is the root justfile: `just bootstrap nix <recipe>`, `just bootstrap mikrotik <recipe>`, `just bootstrap k8s <recipe>`, and `just bootstrap talos <recipe>`; `just --list bootstrap <target>` shows each set.
Every justfile here also works standalone (`just -f bootstrap/<target>/justfile …`).

## Flake discovery

`bootstrap/nix/` is the second `import-tree` root (with `modules/`; the template lives in `modules/inputs.nix`).
Every `.nix` file placed there is loaded as a flake module, so a helper that must not load on its own takes a `_` prefix, exactly as under `modules/`.
Nothing else under `bootstrap/` is auto-imported; aspects read `kubernetes/` and `talos/` by path through `inputs.self + "/bootstrap/…"`, which is why a `.nix` file in those directories (`checks.nix`) is inert data.

## Justfile conventions

- No symlinks into the repo.
  Each justfile derives `root := parent_directory(parent_directory(source_directory()))` and builds `secrets`, `topology`, and friends from it, which resolves identically through the root justfile and standalone.
- No recipe invokes `just` recursively; a nested call re-roots `justfile_directory()`.
  Multi-step flows (`mikrotik run`) are recipe dependencies.
- The ISO recipes keep `[no-cd]` because they address the flake as `.#` and read `result/`; everything else is cwd-independent.
- Mixed interpreters: the file-wide `script-interpreter` is bash for the carried-over ISO recipes; new recipes are nushell via `[script("nu")]`.

## nix/

- `install <host> <addr> [--yes]` wipes `root@<addr>` and installs `nixosConfigurations.<host>` with `nixos-anywhere`.
  It refuses a host without `modules/hosts/<host>/<host>.nix`, stages the host's ed25519 SSH host key from `secrets/hosts/<host>.sops.yaml` as `/etc/ssh/ssh_host_ed25519_key` (so sops-nix derives the host's age identity on first boot), merges any `modules/hosts/<host>/root/` tree, writes `facter.json`, and waits for port 22.
- The stored host keys are OpenSSH format; a PKCS#8 one is converted in place with `ssh-keygen -p`.
  That needs an OpenSSL-linked `ssh-keygen`: Apple's rejects PKCS#8 with "invalid format", so `openssh` and `nixos-anywhere` come from the devshell.
- The iso-key private half is read from `RBN_ISO_KEY`, default `secrets/keys/iso-key`, which `.gitignore` names outright (it has no suffix the generic patterns catch).
  Its `.pub` is tracked and is what `iso.nix` reads through `inputs.self`; a clean clone must build the ISO.
- `iso.nix` keeps the host and aspect name `bootstrap`: `nix-builders.nix` excludes it by that name and the recipes address it by that name.
  `root` on the ISO must stay a POSIX shell; the comment in the file says why.

## mikrotik/

- Every password and the optional `host-key` come from `secrets/hosts/<dc>-<relay>.sops.yaml` and nowhere else.
  That file also seeds the `terraform` user, so `wait` can never present a password the device was not given; the duplicate `terraform-password` under `secrets/<dc>.sops.yaml` is not read here.
- Role and trunk ports come from `topology.toml` (`[network.<dc>-<relay>]`, read with `yq -p toml -oy`); the management IP is `10.42.0.<relay counter>`.
- The admin public key is `RBN_ADMIN_PUBKEY`, default `~/.ssh/id_ed25519.pub`.
  It cannot live beside the justfile because `*.pub` is gitignored there.
- The SSH-host-key import block in `rbn-bootstrap.rsc` is disabled while a bootstrap timeout on relay02 is investigated; `upload` still stages `/relay-host.pem` so re-enabling it is a one-line change in the script.
- `wait` validates TLS against the holonet cert through the devshell's `SSL_CERT_FILE` bundle and resolves the hostname to the management IP itself.

## kubernetes/ and talos/: the k3s/Talos seam

- `cilium.yaml` and `flux-operator.yaml` are k3s `HelmChart` CRs: k3s's helm-controller pulls the charts at runtime.
  They are also the only place a chart version lives; `cilium-values.yaml`, `flux-instance.yaml`, and `flux-agekey.yaml` are distro-neutral.
- The Talos consumer renders the same charts at build time instead (`talos-seeds.nix`) and hands the output to the guest as `cluster.inlineManifests`.
  - `charts.json` is a cache of what that render must fetch — version, URL or OCI reference, and hash per chart — never a second source of the pins.
    `just bootstrap k8s update-charts` rewrites it from the CRs, and the render fails naming that recipe when a CR's `spec.version` and `charts.json` disagree.
  - An HTTP chart's URL is built as `<repo>/<chart>-<version>.tgz`, which is how Helm resolves the relative entries Cilium's index publishes, so no index lookup is needed; a repository publishing absolute URLs elsewhere would 404 and need one.
  - `cilium-values.talos.yaml` is layered after `cilium-values.yaml` as a second `--values` file and carries only keys whose values differ on Talos: KubePrism at `localhost:7445`, Talos's own cgroup mount, and the chart's capability lists minus `SYS_MODULE`, which Talos forbids.
  - The Flux operator render carries its CRDs and a `flux-system` Namespace, because `--create-namespace` and CRD installation are Helm install behaviour a template render does not get.
    The split stays inside `kubernetes/` as two extra files rather than a `k3s/` vs `talos/` subtree, because the manifests themselves remain shared.
- `cilium-values.yaml` sets `bpf.vlanBypass: [0]`.
  Cilium's host datapath (`bpf_host`) drops VLAN-tagged frames on the devices it manages unless their id is listed, and a Talos guest on a k3s node rides a tagged sub-interface of that node's uplink, so without it the guest is silently cut off in both directions.
  The symptom is the guest holding its address while nothing reaches the relay, and `cilium-dbg monitor --type drop` on the hypervisor's Cilium pod shows `VLAN traffic disallowed by VLAN filter`.
  `[0]` allows every id rather than listing guest VLANs, so a new guest needs no edit here; the router, not Cilium, is the isolation boundary, and the kernel drops tags the host has no sub-interface for.
- `flux-instance.yaml` carries the sync path `kubernetes/clusters/<dc-domain>/flux`; k3s re-applies it from the node's generation, and a Talos hypervisor's apply unit re-applies it on change, so it must be edited here, never patched live.
- `talos/machineconfig.yaml` is a `talosctl gen config --config-patch` patch, never a complete config.
  At activation the guest's seed unit runs `gen config <cluster> <endpoint> --with-secrets <bundle from sops>` with this patch and the inline-manifests patch, so the PKI never enters the store; `talos/checks.nix` runs the same generation over a throwaway `gen secrets` bundle and fails the host build on anything `validate --mode cloud` rejects.
  `machineconfig patch` cannot do this merge: it rejects a `gen secrets` bundle as unknown keys.
- The patch sets no hostname: `gen config` emits a `HostnameConfig` document with `auto: stable`, which conflicts with any other hostname setting.
  The Talos aspect passes two more patches, one deleting that document (`$patch: delete`) and one adding a `HostnameConfig` with just `hostname`; merging a hostname onto the generated document fails validation, since `auto` and `hostname` are exclusive.
  The config drive's `meta-data` (`local-hostname`) does not set it: Talos 1.13's nocloud platform recorded no hostname from it, and the node came up as its auto-generated name.
  `talos/checks.nix` asserts the generated hostname, because `talosctl validate` passes without one.
- Its `machine.install.image` pin is read three ways: `just bootstrap talos update-schemas` picks the vendored schema's minor from it, `update-image` builds the Image Factory nocloud URL for the vanilla schematic from it, and the Talos aspect passes its minor to `gen config --talos-version`.
  `image.json` records the image's version, URL, and hash; evaluation fails naming `update-image` when its version disagrees with the pin.
- `image.json` also records the Kubernetes version that Talos release ships (`DefaultKubernetesVersion` in its `pkg/machinery/constants/constants.go` at the pinned tag), and the aspect passes it as `gen config --kubernetes-version`.
  Without it `gen config` uses the talosctl binary's own default, which follows nixpkgs' talosctl, not the installer: talosctl 1.14 emits Kubernetes 1.37, and a 1.13 node rejects the whole config at boot.
  `talosctl validate` does not compare the two, so `talos/checks.nix` asserts the generated kubelet tag instead.

## Schema vendoring

Each target vendors its own schemas in `bootstrap/<target>/schemas/`, refreshed by that target's own `update-schemas` recipe.
Vendored rather than fetched at build time because the build sandbox has no network — and because the same files back the manifests' relative `# $schema: ./schemas/…` modelines, so editor and build always validate against identical schemas.
`schemas/SOURCES.json` records each file's upstream URL, and its upstream version where the schema is versioned.

Neither target reads the other's files.
The two pins answer to different upstreams: the Kubernetes API schemas follow the k3s that nixpkgs ships (`nix eval --raw .#k3s-version`, see `modules/k3s-version.nix`), while the Talos config schema follows `machine.install.image` because Siderolabs versions it by Talos release, publishing per minor rather than per patch.

`bootstrap/kubernetes/checks.nix` ratchets two pins at build time — the Cilium chart against its values schema, and the deployed k3s against the API schemas — so a nixpkgs bump that moves k3s fails the host build until the schemas are refreshed.
Note what the ratchet is for: kubeconform happily validates against a stale-but-valid schema, so nothing but the version comparison catches drift.
The `linkFarm` layout in that file must match its two `-schema-location` templates; a new kind in the bootstrap manifests fails the check until its schema is vendored.

The Talos side ratchets the image and the charts — `image.json` against `machine.install.image`, `charts.json` against the CRs — but not its config schema.
`talos/checks.nix` validates with `talosctl validate` and never reads the vendored schema: the schema's top level is a `oneOf` over every Talos document kind, so `check-jsonschema` scores a v1alpha1 config against sibling branches and reports nonsense.
A stale Talos schema therefore degrades the editor silently and nothing fails; re-run `update-schemas` after bumping the image pin.
