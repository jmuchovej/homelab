# bootstrap Specification

## Purpose

Defines how each kind of infrastructure in the homelab is brought from nothing to the point where its normal management tool takes over: NixOS hosts until `deploy`/`nh` can reach them, MikroTik devices until OpenTofu can configure them, Kubernetes clusters until Flux syncs from the repository, and Talos guests until the host aspect can seed them.
Also fixes where that material lives and how it is reached.

## Requirements

### Requirement: Bootstrap material lives in one tree

All bootstrap material SHALL live under the repository-root `bootstrap/` directory, one subdirectory per target: `bootstrap/nix/` (NixOS installer image and host install), `bootstrap/kubernetes/` (cluster seed manifests, their vendored schemas, and their build check), `bootstrap/mikrotik/` (RouterOS first-boot script and recipes), and `bootstrap/talos/` (Talos machine-config base and its vendored schema).
No bootstrap material SHALL live under `modules/`, `mikrotik/`, or `src/`.
Each subdirectory SHALL be self-contained: it SHALL NOT contain symlinks into other parts of the repository, and SHALL reach repo-root files (`secrets/`, `topology.toml`, `modules/hosts/<host>/`) by a path derived from its own location or from `inputs.self`.
A subdirectory SHALL NOT read another `bootstrap/` subdirectory's files.

#### Scenario: Every target has exactly one home

- **WHEN** the repository is searched for bootstrap recipes, the installer-ISO host definition, the RouterOS first-boot script, the cluster seed manifests, and the Talos machine config
- **THEN** each is found only under its `bootstrap/<target>/` directory, and `modules/hosts/bootstrap/`, `mikrotik/bootstrap/`, and `src/homelab/commands/_bootstrap.py` do not exist

#### Scenario: No symlinks inside the tree

- **WHEN** `bootstrap/` is listed recursively
- **THEN** it contains no symbolic links

#### Scenario: No subdirectory reaches into another

- **WHEN** a `bootstrap/<target>/` directory is inspected for the paths it reads
- **THEN** every path is within its own directory or is a repo-root file, and none names a sibling target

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

### Requirement: Flake discovery of bootstrap Nix

The flake SHALL auto-discover flake modules from `bootstrap/nix/` in addition to `modules/`.
Nothing else under `bootstrap/` SHALL be auto-discovered; Nix consumers of `bootstrap/kubernetes/` and `bootstrap/talos/` SHALL reference those files by path through `inputs.self`.

#### Scenario: Installer host is discovered from the bootstrap tree

- **WHEN** the flake is evaluated with `modules/hosts/bootstrap/` absent
- **THEN** `nixosConfigurations.bootstrap` exists and its ISO image derivation evaluates

#### Scenario: Seed data stays inert

- **WHEN** a `.nix` file under `bootstrap/kubernetes/` or `bootstrap/talos/` is added or changed
- **THEN** it is not imported as a flake module; it affects evaluation only through the aspects that import it by path

### Requirement: NixOS installer image

The repository SHALL build a bootable NixOS installer image for `x86_64-linux` that accepts SSH as `root` and `lab` using the `iso-key` public key tracked at `secrets/keys/iso-key.pub`, keeps `root`'s shell POSIX-compatible so `nixos-anywhere` can copy a closure into it, prints a banner naming the host-install command, and offers the rescue helpers for the repository's impermanence layout.
A recipe SHALL build it (locally or on a named remote builder) and another SHALL copy it onto a mounted Ventoy data partition under a stable filename.

#### Scenario: Image builds from a clean checkout

- **WHEN** `just bootstrap nix test` is run on a fresh clone with no untracked files
- **THEN** the ISO image derivation path is printed and no "file not found" error is raised for the iso-key public key

#### Scenario: Banner names the real command

- **WHEN** the installer image boots and a shell is opened
- **THEN** the banner's install instruction is `just bootstrap nix install <name> <addr>` and the command it names exists

#### Scenario: Private key is never tracked

- **WHEN** the version-control ignore rules are evaluated for `secrets/keys/iso-key` and `secrets/keys/iso-key.pub`
- **THEN** the private key is ignored and the public key is tracked

### Requirement: NixOS host install

A recipe SHALL install a named host onto a target reachable as `root@<addr>` (booted from the installer image or any Linux `nixos-anywhere` can kexec).
It SHALL refuse a host name that has no `modules/hosts/<name>/<name>.nix`; refuse to proceed without an interactive confirmation unless a `--yes`-style flag is given; stage the host's ed25519 SSH host key, decrypted from `secrets/hosts/<name>.sops.yaml`, as `/etc/ssh/ssh_host_ed25519_key` and `.pub` on the target so sops-nix derives the host's age identity on first boot; merge any committed `modules/hosts/<name>/root/` tree into the same staging area; write the hardware report to `modules/hosts/<name>/facter.json`; authenticate with the iso-key private key taken from an explicit path or a default location; and wait for the installed host to answer on SSH before reporting success.
The recipe SHALL NOT depend on the Python CLI.

#### Scenario: Unknown host is refused

- **WHEN** `just bootstrap nix install nope 10.0.0.9` is run
- **THEN** it exits non-zero naming the missing `modules/hosts/nope/nope.nix` before contacting the target

#### Scenario: Host key is staged in OpenSSH format

- **WHEN** the staging directory is inspected just before `nixos-anywhere` runs
- **THEN** `etc/ssh/ssh_host_ed25519_key` is mode 0600 in OpenSSH private-key format, its `.pub` matches it, and both derive from the `host-key` value in the host's sops file

#### Scenario: Install completes

- **WHEN** the recipe is run with confirmation for an existing host against a booted installer
- **THEN** `nixos-anywhere` runs with `--flake .#<name>`, `--generate-hardware-config nixos-facter modules/hosts/<name>/facter.json`, and the staged `--extra-files`, the recipe returns only after the host answers on port 22, and `facter.json` is written

#### Scenario: Hardware report capture

- **WHEN** `just bootstrap nix facter <host> [ssh-target]` is run for an installed host
- **THEN** a valid JSON report is written to `modules/hosts/<host>/facter.json`, and an empty or invalid report leaves the existing file untouched

### Requirement: MikroTik device reaches tofu-manageable state

The MikroTik recipes SHALL take a device at its factory address to a state OpenTofu can manage: the rendered first-boot script SHALL set the identity, management VLAN address, role-specific L3 setup, the `terraform` user with the password OpenTofu uses, the admin SSH key, the holonet TLS certificate, and SSL-only REST.
Role and trunk ports SHALL come from `topology.toml`; the root and terraform passwords and the optional SSH host key SHALL come from `secrets/hosts/<dc>-<relay>.sops.yaml` and from no other file.
The admin public key SHALL come from an operator-supplied path with a documented default.
The `wait` step SHALL succeed only when the device answers the REST API over validated TLS at its management address as the `terraform` user with that same password.

#### Scenario: Render reads one secret source

- **WHEN** `just bootstrap mikrotik render <dc> <relay>` runs
- **THEN** the rendered script is written with mode 0600, contains no unexpanded `${…}` placeholders, and the only sops file read is `secrets/hosts/<dc>-<relay>.sops.yaml`

#### Scenario: Wait uses the same password as render

- **WHEN** `just bootstrap mikrotik wait <dc> <relay>` polls the device
- **THEN** the credential it presents is the `tofu-password` from `secrets/hosts/<dc>-<relay>.sops.yaml`, and `secrets/<dc>.sops.yaml` is not read

#### Scenario: Full chain

- **WHEN** `just bootstrap mikrotik run <dc> <relay> [ip]` is run against a factory-reset device
- **THEN** render, upload, admin-key install, reset, and wait execute in that order as recipe dependencies, and success means `tofu plan` can authenticate to the device

#### Scenario: Missing topology role is an error

- **WHEN** `topology.toml` has no `router` or `switch` role for `<dc>-<relay>`
- **THEN** `render` exits non-zero naming the key, and nothing is uploaded

#### Scenario: Trunk ports are read from the TOML topology

- **WHEN** `just bootstrap mikrotik render <dc> <relay>` runs for a relay whose `topology.toml` entry lists `trunks`
- **THEN** the rendered script's trunk ports are exactly those entries, in order, and a relay with no `trunks` renders with none

### Requirement: Kubernetes cluster seeds from NixOS until Flux syncs

Deploying a NixOS host that runs the Kubernetes server aspect or declares a Talos guest SHALL yield a cluster that, with no manual step, installs the CNI and the Flux operator, applies a FluxInstance syncing this repository at `kubernetes/clusters/<cluster>/flux`, and holds its sops age key in `flux-system/sops-age`.
Every aspect that seeds a cluster, on the host (k3s) or in a guest (Talos), SHALL read the seed manifests from `bootstrap/kubernetes/`, and the host's system build SHALL validate them against their vendored schemas.

#### Scenario: Fresh server reaches GitOps

- **WHEN** a server host is deployed from a clean checkout
- **THEN** the FluxInstance becomes Ready, the `flux-system` GitRepository fetches an artifact from the repository's default branch, and the root Kustomization reconciles `kubernetes/clusters/<dc-domain>/flux`

#### Scenario: Invalid seed manifest fails the build

- **WHEN** a seed manifest under `bootstrap/kubernetes/` violates its schema, or the Cilium chart pin disagrees with the vendored values schema, or the deployed k3s version disagrees with the vendored Kubernetes schema version
- **THEN** the server host's system build fails with the kubeconform or schema-version message, before anything is deployed

#### Scenario: Seed tree is shared by consumers

- **WHEN** the Kubernetes server aspect and the Talos guest aspect are inspected for where they obtain seed manifests and chart pins
- **THEN** both reference `inputs.self + "/bootstrap/…"`, neither carries a private copy of a seed manifest, and the Talos aspect reads the chart repository, name, and version from the same HelmChart manifests k3s applies

### Requirement: Talos renders the k3s chart pins

The chart pins SHALL live only in the k3s HelmChart manifests; a Talos consumer SHALL render the same charts at build time from fixed-output fetches whose versions and hashes are recorded beside the seed manifests, and the host's system build SHALL fail when a recorded chart version disagrees with its HelmChart manifest's pin, naming the recipe that resolves it.

#### Scenario: Chart hash follows the chart pin

- **WHEN** a HelmChart manifest's `spec.version` changes and `just bootstrap k8s update-charts` has not been run
- **THEN** a host declaring a Talos guest fails to build naming the recipe, and a host running only k3s builds unchanged

#### Scenario: Rendered seeds validate for Talos

- **WHEN** a host declaring a Talos guest is built
- **THEN** the build renders the Cilium and Flux operator charts with the shared values merged under the Talos overlay, validates the rendered manifests and the FluxInstance with kubeconform against the vendored schemas, and fails on any violation

### Requirement: Talos values overlay

Values a Talos node needs that a k3s node does not SHALL live in a Talos overlay beside the shared values file, and the overlay SHALL carry only the keys whose values differ between the two distributions.

#### Scenario: Overlay is minimal

- **WHEN** the Talos values overlay is compared with the shared values file
- **THEN** every key in the overlay either differs in value from the shared file or is absent from it, and no key restates a shared value

### Requirement: Talos machine-config base

The non-secret half of a Talos control-plane machine config SHALL live at `bootstrap/talos/machineconfig.yaml` as a configuration patch with `@marker@` placeholders for the cluster identity, the control-plane endpoint, and the node's address, gateway, and interface selector.
The host's system build SHALL validate it over a throwaway secrets bundle and SHALL fail if the result is invalid for a cloud-platform node.
Its image pin SHALL be what the `talos` submodule's `update-schemas` and `update-image` recipes read, and no other target's recipe SHALL read it.

#### Scenario: Rendered base validates

- **WHEN** a host declaring a Talos guest is built
- **THEN** the build generates a configuration from a throwaway secrets bundle with the rendered base as a patch, runs `talosctl validate` on it in cloud mode, and fails if the configuration is invalid

#### Scenario: Schema pin follows the image pin

- **WHEN** `just bootstrap talos update-schemas` runs
- **THEN** the Talos schema it vendors into `bootstrap/talos/schemas/` matches the minor version of `machine.install.image` in `bootstrap/talos/machineconfig.yaml`

### Requirement: Talos guest hostname and resolvers

The Talos machine-config base SHALL name public resolvers as the node's nameservers and SHALL NOT set the hostname, which the Talos guest aspect SHALL set by replacing the generated configuration's `HostnameConfig` document with one naming the guest.

#### Scenario: Hostname is set by the generated configuration

- **WHEN** the rendered base and the generated machine configuration are inspected, and the guest has booted
- **THEN** the base sets no hostname, the generated configuration's only `HostnameConfig` document names the guest and carries no `auto` mode, the host build fails if it does not, and the booted guest reports that name as its hostname and its Kubernetes node name

#### Scenario: Base names public resolvers

- **WHEN** the rendered base is inspected
- **THEN** its nameservers are public resolvers, and neither the node's gateway nor any private address is among them

### Requirement: Talos machine config is generated at activation

The Talos guest aspect SHALL render the machine-config base by path and SHALL generate the complete machine configuration and the Talos client configuration at activation by applying the rendered patch over a configuration generated from the cluster's secrets bundle held in sops, so that no secret ever enters the Nix store.

#### Scenario: Secrets bundle is the only secret input

- **WHEN** the inputs to the activation-time generation are enumerated
- **THEN** exactly one is read from sops, it is the cluster's secrets bundle, and the rendered base, the overlay, the seed manifests, and the image are store paths

### Requirement: Talos image is a pinned fixed-output fetch

The Talos operating-system image SHALL be a fixed-output fetch whose URL and hash are recorded in `bootstrap/talos/`, and the host's system build SHALL fail when the recorded version disagrees with the image pin in `bootstrap/talos/machineconfig.yaml`.

#### Scenario: Image hash follows the image pin

- **WHEN** `machine.install.image` is bumped and `just bootstrap talos update-image` has not been run
- **THEN** a host declaring a Talos guest fails to build naming the recipe, and after the recipe runs the recorded URL names the new version and the build succeeds

### Requirement: Vendored schemas live beside the manifests they validate

Every JSON schema the repository vendors for bootstrap material SHALL live under the `bootstrap/<target>/schemas/` directory of the target whose files it validates, and no repository-root tree SHALL exist to hold vendored schemas.
Each such directory SHALL carry a `SOURCES.json` recording, per schema file, the upstream URL it was fetched from and the upstream version that URL pins where the schema is versioned.

Each target SHALL refresh its own schemas through a recipe of its own `bootstrap/` submodule, and that recipe SHALL read only files within its own target directory.
No target's refresh recipe SHALL read another target's files to decide what to fetch.

Manifests SHALL reference their schema by a path relative to the manifest, and the build check SHALL read the same files, so that an editor and the build validate against identical schemas.
Vendoring SHALL remain the mechanism rather than fetching at build time, because the build sandbox has no network.

#### Scenario: Schemas are reachable from the manifest without leaving the tree

- **WHEN** a bootstrap manifest's schema modeline is resolved relative to that manifest
- **THEN** it names a file under the same `bootstrap/<target>/schemas/` directory, and no modeline resolves outside `bootstrap/<target>/`

#### Scenario: No repository-root schema tree remains

- **WHEN** the repository is searched for vendored schema files
- **THEN** every one is found under a `bootstrap/<target>/schemas/` directory, and `vendor/` does not exist

#### Scenario: Each target refreshes only its own schemas

- **WHEN** a target's schema-refresh recipe runs
- **THEN** it writes only into its own `bootstrap/<target>/schemas/`, and it reads no file belonging to another target

### Requirement: Kubernetes schema pin follows the shipped k3s version

The Kubernetes API schemas vendored for the seed manifests SHALL be those of the Kubernetes version the clusters actually run, taken from the version of the k3s package the Kubernetes server aspect deploys.
The repository SHALL expose that version so the refresh recipe can read it without evaluating a named host, so that no host is privileged as the one the schema pin is derived from.

The host's system build SHALL fail when the vendored Kubernetes schema version disagrees with the deployed k3s version, naming the recipe that resolves it.
This is the same ratchet the Cilium values schema already has against the Cilium chart pin.

#### Scenario: Schema pin follows a k3s bump

- **WHEN** the k3s version the Kubernetes server aspect deploys changes and the vendored schemas are not refreshed
- **THEN** the server host's system build fails naming the schema-refresh recipe, before anything is deployed

#### Scenario: Pin is derived without naming a host

- **WHEN** the schema-refresh recipe determines which Kubernetes schema version to fetch
- **THEN** it obtains the k3s version from a repository-level output, and no host name appears in how that version is resolved
