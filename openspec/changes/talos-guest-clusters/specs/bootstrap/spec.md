## MODIFIED Requirements

### Requirement: Root just entry point

The root justfile SHALL expose a `bootstrap` module loaded from `bootstrap/justfile`, which SHALL expose `nix`, `mikrotik`, `k8s`, and `talos` submodules.
Recipes SHALL be invocable through the root justfile (`just bootstrap <target> <recipe> …`) and SHALL NOT invoke `just` recursively; multi-step flows SHALL be expressed as recipe dependencies.
The host hardware-report capture (`facter`) SHALL be a recipe of the `nix` submodule and SHALL NOT exist in the root justfile.
No bootstrap-phase recipe SHALL be reachable through a module loaded from a configuration-phase tree.

#### Scenario: Modules list

- **WHEN** `just --list bootstrap`, `just --list bootstrap nix`, and `just --list bootstrap mikrotik` are run at the repository root
- **THEN** each succeeds, `nix` lists `test`, `make`, `sync`, `install-ventoy`, `facter`, and `install`, and `mikrotik` lists `render`, `upload`, `install-ssh-key`, `reset`, `wait`, and `run`

#### Scenario: Schema refresh is reachable per target

- **WHEN** `just --list bootstrap k8s` and `just --list bootstrap talos` are run at the repository root
- **THEN** each succeeds, `k8s` lists `update-schemas` and `update-charts`, and `talos` lists `update-schemas` and `update-image`

#### Scenario: Root facter is gone

- **WHEN** `just --list` is run at the repository root
- **THEN** no `facter` recipe is listed at the root, and `just --list mikrotik` still lists the OpenTofu REST helpers

### Requirement: Kubernetes cluster seeds from NixOS until Flux syncs

Deploying a NixOS host that includes the Kubernetes server aspect, or that declares a Talos guest, SHALL yield a cluster that, without any manual step, installs the CNI, installs the Flux operator, applies a FluxInstance whose sync source is this repository at `kubernetes/clusters/<cluster>/flux`, and holds the cluster's sops age key in the `flux-system/sops-age` Secret.
The seed manifests SHALL be read by path from `bootstrap/kubernetes/`, SHALL validate against the schemas vendored alongside them in `bootstrap/kubernetes/schemas/` as part of the host's system build, and SHALL be the single source for any NixOS aspect that seeds a cluster, whether the cluster runs on the host (k3s) or in a guest the host provisions (Talos).
The chart pins SHALL live only in the k3s HelmChart manifests; a Talos consumer SHALL render the same charts at build time from fixed-output fetches whose versions and hashes are recorded beside the seed manifests, and the host's system build SHALL fail when a recorded chart version disagrees with its HelmChart manifest's pin, naming the recipe that resolves it.
Values a Talos node needs that a k3s node does not SHALL live in a Talos overlay beside the shared values file, and the overlay SHALL carry only the keys whose values differ between the two distributions.

#### Scenario: Fresh server reaches GitOps

- **WHEN** a server host is deployed from a clean checkout
- **THEN** the FluxInstance becomes Ready, the `flux-system` GitRepository fetches an artifact from the repository's default branch, and the root Kustomization reconciles `kubernetes/clusters/<dc-domain>/flux`

#### Scenario: Invalid seed manifest fails the build

- **WHEN** a seed manifest under `bootstrap/kubernetes/` violates its schema, or the Cilium chart pin disagrees with the vendored values schema, or the deployed k3s version disagrees with the vendored Kubernetes schema version
- **THEN** the server host's system build fails with the kubeconform or schema-version message, before anything is deployed

#### Scenario: Seed tree is shared by consumers

- **WHEN** the Kubernetes server aspect and the Talos guest aspect are inspected for where they obtain seed manifests and chart pins
- **THEN** both reference `inputs.self + "/bootstrap/…"`, neither carries a private copy of a seed manifest, and the Talos aspect reads the chart repository, name, and version from the same HelmChart manifests k3s applies

#### Scenario: Chart hash follows the chart pin

- **WHEN** a HelmChart manifest's `spec.version` changes and `just bootstrap k8s update-charts` has not been run
- **THEN** a host declaring a Talos guest fails to build naming the recipe, and a host running only k3s builds unchanged

#### Scenario: Rendered seeds validate for Talos

- **WHEN** a host declaring a Talos guest is built
- **THEN** the build renders the Cilium and Flux operator charts with the shared values merged under the Talos overlay, validates the rendered manifests and the FluxInstance with kubeconform against the vendored schemas, and fails on any violation

#### Scenario: Overlay is minimal

- **WHEN** the Talos values overlay is compared with the shared values file
- **THEN** every key in the overlay either differs in value from the shared file or is absent from it, and no key restates a shared value

### Requirement: Talos machine-config base

The non-secret half of a Talos control-plane machine config SHALL live at `bootstrap/talos/machineconfig.yaml` as a configuration patch with `@marker@` placeholders for the cluster identity, the control-plane endpoint, the node's static address, gateway, and interface selector, SHALL name public resolvers as the node's nameservers, and SHALL NOT set the hostname, which the Talos guest aspect SHALL set by replacing the generated configuration's `HostnameConfig` document with one naming the guest.
The Talos guest aspect SHALL render it by path and SHALL generate the complete machine configuration and the Talos client configuration at activation by applying the rendered patch over a configuration generated from the cluster's secrets bundle held in sops, so that no secret ever enters the Nix store.
The host's system build SHALL validate the same generation with a throwaway secrets bundle and SHALL fail if the result is invalid for a cloud-platform node.
The Talos image pin in that file SHALL be the value the `talos` submodule's `update-schemas` and `update-image` recipes read, SHALL be read by no other target's recipe, and the operating-system image SHALL be a fixed-output fetch whose URL and hash are recorded in `bootstrap/talos/` and SHALL fail the host build when the recorded version disagrees with the image pin.

#### Scenario: Rendered base validates

- **WHEN** a host declaring a Talos guest is built
- **THEN** the build generates a configuration from a throwaway secrets bundle with the rendered base as a patch, runs `talosctl validate` on it in cloud mode, and fails if the configuration is invalid

#### Scenario: Hostname is set by the generated configuration

- **WHEN** the rendered base and the generated machine configuration are inspected, and the guest has booted
- **THEN** the base sets no hostname, the generated configuration's only `HostnameConfig` document names the guest and carries no `auto` mode, the host build fails if it does not, and the booted guest reports that name as its hostname and its Kubernetes node name

#### Scenario: Base names public resolvers

- **WHEN** the rendered base is inspected
- **THEN** its nameservers are public resolvers, and neither the node's gateway nor any private address is among them

#### Scenario: Schema pin follows the image pin

- **WHEN** `just bootstrap talos update-schemas` runs
- **THEN** the Talos schema it vendors into `bootstrap/talos/schemas/` matches the minor version of `machine.install.image` in `bootstrap/talos/machineconfig.yaml`

#### Scenario: Image hash follows the image pin

- **WHEN** `machine.install.image` is bumped and `just bootstrap talos update-image` has not been run
- **THEN** a host declaring a Talos guest fails to build naming the recipe, and after the recipe runs the recorded URL names the new version and the build succeeds

#### Scenario: Secrets bundle is the only secret input

- **WHEN** the inputs to the activation-time generation are enumerated
- **THEN** exactly one is read from sops, it is the cluster's secrets bundle, and the rendered base, the overlay, the seed manifests, and the image are store paths
