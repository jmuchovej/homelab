## Context

See `proposal.md` — Why, and "What this is — and what it is not" for the six verified findings against the prototype.

The constraints that shape the design, each checked against the pinned source or by running the tool:

- **The hypervisor's uplink is load-bearing.**
  `da-vcx-1` carries k3s, Cilium in native-routing mode, the iBGP session to the router, and dnsmasq on `enp7s0`, managed by NetworkManager with `useDHCP = false` and a router-side reservation at `10.32.11.1`.
  NixOS's scripted `networking.vlans` creates `<name>-netdev` units independently of NetworkManager, and `networking.networkmanager.unmanaged` is an additive list, so a tagged sub-interface can be added without touching the uplink's own configuration.
- **NixVirt's shape.**
  The module exposes `virtualisation.libvirt.{enable,package,connections.<uri>.{domains,networks,pools}}`; each domain is `{ definition, active, restart }`; objects are defined by `nixvirt.service` after `libvirtd.service`.
  `templates.linux` takes `name`, `uuid`, `vcpu`, `memory`, `storage_vol`, `install_vol`, `bridge_name`, `net_iface_mac`, renders a `type="bridge"` interface, and bakes `packages.qemu` from NixVirt's own nixpkgs (nixos-24.11: libvirt 10.9, qemu 9.1) into `devices.emulator`; `virtualisation.libvirtd.package` defaults to the same channel's libvirt through `mkDefault`.
  The XML generator accepts `interface type="direct"` with `source dev=… mode=…`, so macvtap is expressible in a definition written by hand as readily as in an override of the template.
  The template also renders SPICE graphics, a virtio video device with 3D acceleration, an `ich9` sound device, four USB redirectors, a SPICE channel, and a guest-agent channel, none of which a headless Talos node uses.
- **qemu's privileges.**
  `virtualisation.libvirtd.qemu.runAsRoot` defaults to `true` in the pinned nixpkgs, nothing in this tree sets it, and the tree enables neither AppArmor nor SELinux, so the process a guest would escape into is root on the hypervisor with no confinement beyond qemu's own.
  No host includes the Windows guest aspect today; its one use, on `da-vcx-1`, is commented out.
- **talosctl facts.**
  `gen secrets` writes a bundle with top-level `cluster`, `secrets`, `trustdinfo`, and `certs`, which `machineconfig patch` rejects as unknown keys.
  `gen config <name> <endpoint> --with-secrets <bundle> --config-patch @<file> --output-types controlplane,talosconfig --talos-version v1.13` produces a valid control-plane config and a talosconfig; nixpkgs ships talosctl 1.14.0, which also emits a `HostnameConfig` document in `auto: stable` mode that conflicts with any v1alpha1 hostname.
  The generated config enables KubePrism on port 7445.
  `validate --mode cloud` and `--mode metal` both pass once the hostname is removed from the base; the config is about 11 KB before inline manifests.
- **Talos on nocloud.**
  The config drive is an ISO labelled `cidata` holding `user-data` (the machine config) and `meta-data` (`local-hostname`); an optional `network-config` is not needed when the machine config carries the network.
  The Image Factory serves `nocloud-amd64.raw.xz` per schematic and version; for the pinned `v1.13.7` under the vanilla schematic (`376567988ad370138ad8b2698212367b8edcb69b5fd68c80be1f2ec7d603b4ba`, the default `gen config` prints) it answers HTTP 200 at 204 MB.
  Inline manifests are created once and never updated by Talos.
- **Cilium on Talos.**
  The Talos guide's `helm template` sets `k8sServiceHost=localhost`, `k8sServicePort=7445`, `cgroup.autoMount.enabled=false`, `cgroup.hostRoot=/sys/fs/cgroup`, and explicit capability lists for the agent and clean-state containers, with `cluster.network.cni.name: none` and `cluster.proxy.disabled: true` in the machine config.
  Cilium's chart does not ship CRDs; the operator registers them at runtime, so the rendered output is a few hundred kilobytes.
- **The seed tree.**
  `bootstrap/kubernetes/cilium.yaml` pins `helm.cilium.io` `cilium` `1.19.5`; `flux-operator.yaml` pins `oci://ghcr.io/controlplaneio-fluxcd/charts/flux-operator` `0.52.0`; `flux-instance.yaml` takes `@dc-domain@`; `flux-agekey.yaml` takes `@agekey@` from a sops placeholder.
  `bootstrap/kubernetes/checks.nix` already ratchets the Cilium chart version against the vendored values schema, which is the shape the chart-hash ratchet copies.
- **Secret tiers.**
  `lib.rbn.get-secret'` reads `secrets/secrets.sops.yaml`, encrypted to `john`, `lab`, and every host; the per-cluster Flux age keys for `waypoints.so` and `fare.fyi` already live there under `kubernetes/flux/<cluster>/age-key`.
  `.sops.yaml` carries `da-flux` and `en-flux` recipients and one creation rule per cluster tree; `waypoints-flux` is not registered yet.
- **The router.**
  `holonet.tofu` builds `vlans-for[dc]` as every catalog VLAN merged with `networks.<dc>.<vlan>` overrides, with no per-site filter, so a catalog VLAN exists on every relay in both datacenters.
  Ports are `access` (one VLAN untagged, as pvid) or `trunk` (every VLAN tagged); nothing carries one VLAN untagged and others tagged.
  The IPv4 forward chain has no inter-VLAN drop: `vlan-cidrs` reach the WAN and the VIP on 80 and 443 by explicit rules, and everything else between VLANs falls through to RouterOS's default accept.
  ZeroTier's managed routes cover each datacenter's lab network only.
- **What the router gives a new VLAN by default.**
  `fwd_vlans_to_vip` admits every `vlan-cidrs` member to the homelab ingress VIP on 80 and 443, and the hairpin masquerade rewrites any `10.0.0.0/8` source bound for the VIP to the router's own address, so the gateway cannot tell a guest VLAN from the lab.
  The router is itself a ZeroTier member whose `zt1` is in the LAN list, and every NixOS host trusts `zt+` wholesale, so whatever the router forwards from a VLAN to an overlay address is accepted on every port; the overlay is `10.42.32.0/19`.
  The router's resolver forwards to the homelab VIP first and serves the homelab's split-horizon records, and `input_dns_allow` opens it to every `vlan-cidrs` member.
  An `rfc1918` address list already exists for the WAN dst-nat rules.
  Destination NAT is decided on a connection's first packet, before any TLS server name exists, so the router cannot choose between two clusters' ingress by hostname.
- **ZFS.**
  A copy-on-write filesystem writes every changed block somewhere new, so space allocated to a file once is not space guaranteed to it later, and qcow2 preallocation reserves nothing; the guarantee ZFS offers is a dataset's `refreservation`.
  `zfs.datasets` creates the datasets a host declares, sets their properties on every run, and never destroys one, but it reads host data, which an aspect cannot add to.
- **den.**
  Host schema is colocated with the aspect that reads it, `nfs.mounts` is the precedent for a list of typed submodules on a host, and the gate deduplicates named aspects by identity while anonymous parametric includes land once per inclusion.

## Goals / Non-Goals

**Goals:**

- A guest is a few lines of host data; the aspect is included once and never edited to add a cluster.
- The hypervisor's existing network, Cilium, BGP, and DNS configuration is byte-for-byte unaffected by declaring a guest.
- The host build fails on an invalid machine config, an invalid rendered seed, or a stale hash, before anything is deployed.
- Everything that is a secret stays out of the store and off the workstation; everything that is not is reproducible from the flake.
- The seed tree and the chart pins remain single-sourced across k3s and Talos.
- A compromise of a guest cluster reaches no private address outside the guest's own VLAN, and the process it would have to escape into is neither root nor larger than the guest needs.

**Non-Goals (design-level, beyond the proposal's):**

- Live migration, snapshots, or backup of guest disks; a guest cluster's durable state is whatever Flux reconciles plus its own storage.
  Where that storage outgrows the system disk it is a second virtual disk on the hypervisor's NAS-backed mount (proposal Non-goals), never an export the guest mounts.
- A Talos upgrade path through the aspect; `talosctl upgrade` against the installer pin is an operator action until a second guest exists to justify automating it.
- A final drop on the forward chain, or isolation of `guest` and `iot`; D11 isolates the VLANs that ask for it and leaves every other inter-VLAN flow as it is.
- Confinement of qemu beyond an unprivileged account and a small device model; AppArmor or sVirt is a host-wide security framework this tree does not run.

## Decisions

### D1: Guests are a typed host-schema attribute, not repeated functor includes

**Chosen:** `den.schema.host.options.talos.guests` is an `attrsOf (submodule …)` keyed by cluster domain, declared in `talos.nix`, and `<rbn/system/virtualization/talos>` is a plain aspect whose `nixos` function maps over `host.talos.guests` and `lib.mkMerge`s one block per guest.
Per-guest fields: `address` (required), `vlan` (required, the name of a `topology.toml` VLAN marked `isolated`, asserted), `vcpus` (default 4), `memory` in GiB (default 8), `disk-size` in GiB (default 64), and `name` (default derived).
The hypervisor-wide fields live on the base: `virtualization.uplink` (required once any guest exists, asserted) and `virtualization.images-dataset` (default `warp/vms`), under which each guest gets a dataset of its own (D13).

**Why:** the ask is N guests on one host from data, and `nfs.mounts` already shows how this repo does N-of-a-thing per host: typed, defaulted, described, read as `host.*`.
A single include also means the libvirt import question cannot recur, because there is exactly one `nixos` function to hold it.

**Alternatives:**

- _Repeated `__functor` includes_ — works once the libvirt base is extracted, because den does not deduplicate anonymous parametric includes; costs untyped parameters, a growing include block, and a second place to look for what a host runs.
- _One aspect per cluster_ — what the ask rules out.

### D2: One libvirt base, shared by every guest aspect

**Chosen:** `<rbn/system/virtualization/libvirt>` owns the NixVirt import at class level, `virtualisation.libvirt.enable`, `virtualisation.libvirtd.package = pkgs.libvirt`, `virtualisation.libvirtd.qemu.runAsRoot = false` (D12), the operator group membership that `virtualization/operator` carries today, `virt-manager` and `qemu-utils` on the path, and the `virtualization.{uplink,images-dataset}` schema.
`mk-uuid` and the MAC derivation move to `lib.rbn` so neither guest aspect carries a private copy.
Every domain definition overrides `devices.emulator` to this flake's `pkgs.qemu`.
`win11.nix` includes the base and drops its own import; its NAT network and GPU hook are untouched.

**Why:** the duplicate-import failure is structural, and the fix is also the fix for the version drift: one place decides which libvirt and which qemu a hypervisor runs.
NixVirt's value is its XML generator and activation helper, not its package pins.
`virtualisation.libvirt.package` stays at NixVirt's default: it feeds only NixVirt's activation helper, whose Python bindings come from NixVirt's pinned channel and fail to build against a newer libvirt (verified: 10.9 bindings against libvirt 12.8).
The helper is a client of the daemon, and libvirt's remote protocol is compatible across versions, so the cost is one extra libvirt client library in the closure, not a second daemon.

**Alternatives:**

- _Import NixVirt from `den.default.nixos.imports`_ — lands the module on every NixOS host including those with no guests; `virtualisation.libvirt.enable` defaults to false so it is inert, but a hypervisor concern does not belong in the universal floor.
- _Keep NixVirt's packages_ — a libvirt daemon and a qemu two majors behind the ones this flake ships.
- _Make NixVirt's nixpkgs follow this flake's_ — one libvirt closure, but NixVirt's helper hard-codes Python 3.11, which a newer nixpkgs need not carry, and it changes `flake.lock`.

### D3: Attachment is a tagged sub-interface of the uplink and macvtap, with no Linux bridge

**Chosen:** for each guest the aspect declares `networking.vlans."<uplink>.<id>" = { id; interface = uplink; }`, adds `interface-name:<uplink>.<id>` to `networking.networkmanager.unmanaged`, and renders the domain's interface as `type = "direct"; source = { dev = "<uplink>.<id>"; mode = "bridge"; }` with a virtio model and the derived MAC.
The hypervisor holds no address on the sub-interface.
The sub-interface's `<uplink>.<id>-netdev` unit gets `restartIfChanged = false`: its script deletes and recreates the device, which destroys the running guest's macvtap and leaves the guest up with a dead NIC (found on the first deploy), and the unit changes whenever nixpkgs moves the tools on its `PATH`.
On a hypervisor that is also a k3s node, Cilium's host datapath drops VLAN-tagged frames on the uplink unless the shared values set `bpf.vlanBypass`; they set `[0]` (found on the first deploy, as `VLAN traffic disallowed by VLAN filter`).

**Why:** the uplink is the interface the cluster depends on, and enslaving it to a bridge means moving its address, its routes, Cilium's device selection, and the BGP session onto a new interface on a live node.
A tagged sub-interface adds a device without changing any existing one.
macvtap in bridge mode forwards between the guest and the wire without a Linux bridge, so `br_netfilter` and the nftables forward chain never see guest traffic, and the one thing macvtap cannot do — deliver frames between the guest and the hypervisor's own stack on the same interface — is irrelevant because the hypervisor has no presence on that VLAN; its traffic to the guest goes up the lab VLAN, through the router, and back down the guest VLAN like everyone else's.

**Alternatives:**

- _A Linux bridge over the sub-interface_ — the template's native shape and equally valid; costs a bridge device per guest and a check that `br_netfilter` (which Cilium and k3s may load) is not filtering bridged frames.
- _A bridge over the uplink itself_ — the classic libvirt layout; rejected for the surgery above.
- _NixVirt's NAT network_ — boots today, but the apiserver is behind the hypervisor's NAT and the guest is unreachable from the LAN.

### D4: The VLAN is named, the address is declared, the rest is derived

**Chosen:** `vlan` names a `topology.toml` catalog entry; the aspect reads `topology.toml` through `lib.importTOML` (as `kubernetes.nix` already does for `clients`) to obtain the VLAN id, CIDR prefix length, and gateway.
`address` is the only per-guest network literal; the endpoint is `https://<address>:6443`, and the base renders a `machine.network.interfaces` entry selecting the NIC by the derived MAC (`deviceSelector.hardwareAddr`) with the address and a default route via the gateway.
The nameservers are `9.9.9.9` and `1.1.1.1`, written as literals in the base because they are the same for every guest.
For `waypoints.so`: VLAN `talos-waypoints`, id 64, `10.64.0.0/16`, gateway `10.64.0.1`, DHCP ranges `10.64.0.20-10.64.0.255` and `10.64.2.0-10.64.255.254` (keeping `.1.0/24` free for a future LoadBalancer pool and `.1x.1` for nodes, mirroring lab), node at `10.64.11.1` (the hypervisor's suffix, as `da-vcx-1` is `10.32.11.1` on lab).
VLAN names carry the `talos-` prefix so the catalog says what occupies a VLAN, not only which cluster it serves.

**Why:** `topology.toml` is where the router's VLANs are declared, so naming the VLAN instead of restating its numbers means the guest and the router cannot disagree.
A static address in the machine config is the Talos norm, and it keeps the router out of the guest's identity: there is no lease to expire and no reservation to drift from the declaration.
The gateway is not the resolver because the router's resolver forwards to the homelab VIP and serves the homelab's split-horizon records; a guest that never asks it has no query path into the homelab's DNS and learns none of its names, and D11 can then close the router to the VLAN entirely.

**Alternatives:**

- _The gateway as nameserver_ — one fewer literal; it makes the homelab's resolver a dependency of the guest and needs the router's DNS left open to the guest VLAN.
- _DHCP reservation keyed on the derived MAC_ — the house pattern for bare-metal nodes and the coolify runners; rejected here because it declares the address a second time in tofu and makes a Kubernetes node's identity lease-dependent.
- _cloud-init `network-config` on the config drive_ — equivalent effect in a second configuration language.
- _`vlan` as a bare id_ — no lookup, but the gateway and prefix would have to be repeated per guest.

### D5: The machine config is generated at activation from a sops bundle and a store patch

**Chosen:** the seed unit runs `talosctl gen config <cluster> <endpoint> --with-secrets <bundle from sops> --config-patch @<rendered base> --config-patch @<HostnameConfig delete> --config-patch @<HostnameConfig with hostname> --config-patch @<inline-manifests patch> --output-types controlplane,talosconfig --talos-version <installer minor> --kubernetes-version <image.json kubernetes> --with-docs=false --with-examples=false` into a root-only directory under `/var/lib/talos/<name>/`, then builds the cidata ISO with `user-data` and a `meta-data` carrying `local-hostname: <name>`.
The base in `bootstrap/talos/machineconfig.yaml` becomes a strategic-merge patch: it keeps `machine.type`, `machine.install`, `machine.features`, and the `cluster` block, gains the network block from D4, and loses `machine.network.hostname`.
The `--talos-version` value is the minor of `machine.install.image`, parsed from the same file, so the generator always targets the installed release regardless of which talosctl nixpkgs ships.
`--talos-version` does not choose the Kubernetes version, though: `gen config` defaults that to its own binary's, and a 1.13 node rejected the 1.37 that talosctl 1.14 emits (found on the first boot).
So `image.json` also records the Kubernetes version the pinned Talos release ships, read by `update-image` from that tag's source, and it is passed as `--kubernetes-version`.
The hostname is set in the configuration, not by the config drive: the nocloud `meta-data` the seed writes was never read for it (the first guest's `platformmetadata` recorded no hostname, and it came up as its auto-generated name).
`gen config` emits `HostnameConfig { auto: stable }`, and `auto` and `hostname` are exclusive, so the aspect deletes that document with one patch and adds one carrying only `hostname: <name>` with the next.
The build check runs `gen secrets` into a throwaway bundle, the same `gen config`, `validate --mode cloud`, and assertions that the generated kubelet tag is that version and the `HostnameConfig` names the guest, since `validate` checks neither.

**Why:** this is the one route that works (Context), and it yields the talosconfig as a by-product.
Generating at activation is what keeps the PKI out of the store; the patch model keeps the hand-written half small and schema-valid on its own.
Replacing the generated `HostnameConfig` resolves its conflict with an explicit hostname without pinning talosctl to a minor nixpkgs no longer ships.

**Alternatives:**

- _Store the secrets in machine-config shape and keep `machineconfig patch`_ — would require hand-extracting ten fields from the bundle into a second secret with no tool support; one mistake is a cluster that cannot form.
- _Pin talosctl to 1.13 via `pkgs.stable`_ — removes the hostname workaround; costs a second nixpkgs evaluation for one binary and ties the hypervisor's talosctl to a channel.
  Revisit when the installer pin moves to 1.14 and the two agree again.

### D6: Seeds render at build time from fixed-output fetches, and the seed tree stays single-sourced

**Chosen:** `bootstrap/kubernetes/charts.json` records, per chart, the version, the fetch URL or OCI reference, and the output hash; `just bootstrap k8s update-charts` reads each HelmChart CR's `spec.{repo,chart,version}`, fetches, and rewrites the file.
An HTTP chart's URL is constructed as `<repo>/<chart>-<version>.tgz` rather than looked up in the repository index: `helm repo index` publishes relative filenames, which Helm joins onto the repo base, and Cilium's index does exactly that (`urls: [cilium-1.19.5.tgz]`), so the construction yields the same URL Helm would resolve, without a second fetch.
Should a future chart's repository publish absolute URLs pointing elsewhere, the fetch 404s and the build fails naming the chart, and the recipe gains an index lookup at that point.
At build time the render derivation reads each CR's `spec.version` with `yq` and fails if `charts.json` disagrees, naming `update-charts`, so the comparison costs no import-from-derivation; it realises each chart as a fixed-output derivation (`fetchurl` for the HTTP tarball, a `helm pull`-based FOD for the OCI reference), passes `cilium-values.yaml` and then `cilium-values.talos.yaml` as two `--values` files so Helm's own deep merge layers the overlay, and runs `helm template` for Cilium and for the Flux operator (with `--include-crds` and a `flux-system` Namespace, since `--create-namespace` is an install flag), followed by kubeconform against the vendored schemas with missing CRD schemas ignored.
The rendered Cilium, Flux operator, and FluxInstance (rendered with `dc-domain = <cluster>`) are store files, and so is the inline-manifests patch that embeds them; the `sops-age` Secret is a `sops.templates` entry with the age-key placeholder, and the seed unit appends it to the patch with `yq` at activation.
Embedding the store files in the template's content instead would read derivation outputs at evaluation.
The overlay carries only `k8sServiceHost`, `k8sServicePort`, `cgroup.*`, and `securityContext.capabilities.*`.

**Why:** Talos needs rendered manifests before a cluster exists, and build time is where a render is reproducible and checkable.
Fixed-output fetches are the sandbox's sanctioned network access, and a hash file refreshed by a recipe is the same shape as the vendored schemas, so the ratchet that already catches a stale schema catches a stale chart.
Reading the pins from the k3s CRs rather than restating them keeps "one place the version lives" true for both distributions, which is what the bootstrap capability promises.

**Alternatives:**

- _Render at activation on the hypervisor_ — mirrors k3s pulling at runtime and needs no hashes; costs a network dependency on every `nh os switch` and no build-time validation of the render.
  Rejected by the fork decision.
- _Vendor the rendered manifests_ — reproducible without hashes, but hundreds of kilobytes of generated YAML in the tree that drift from the pins silently.
- _Install the Cilium chart through Flux after bootstrap_ — Flux's pods need a CNI to schedule; and the da cluster deliberately keeps Cilium NixOS-managed rather than Flux-managed, which D7 preserves.

### D7: Three units per guest; apply is the Talos analogue of k3s re-reading its manifests

**Chosen:** `talos-seed-<name>` (after `nixvirt.service`, which is what defines the domain, and after the pool is imported and mounted): creates the guest's dataset with its reservation if absent (D13), creates the disk in it from the image if absent (`xz -dc | qemu-img convert -f raw -O qcow2`, then `qemu-img resize` to `disk-size`), generates the config and talosconfig, writes the ISO beside the disk, and `virsh start`s the domain unless it is already running.
NixVirt declares the domain `active = null` and `restart = false`: `active = false` makes `nixvirt.service` destroy a running domain every time it runs, which any activation that changes a domain definition triggers, and `restart = null` would hard-reset the guest on a changed definition; with both, NixVirt never changes the guest's run state, and a changed definition takes effect on the guest's next restart.
`talos-bootstrap-<name>` (after seed): `talosctl --talosconfig … -n <address> bootstrap`, retried until success or `AlreadyExists`.
`talos-apply-<name>` (after bootstrap, `restartTriggers` on the rendered base, the overlay, the rendered seeds, and the sops template): `talosctl apply-config --file <user-data>`, then `talosctl kubeconfig` into a root-only path and `kubectl apply --server-side --force-conflicts` of the seed manifests and the age-key Secret.
All three are `RemainAfterExit` and `wantedBy multi-user.target`, so a hypervisor reboot re-runs them and restarts the guest.
The base sets libvirt's `onBoot = "ignore"` and `onShutdown = "shutdown"`: by default `libvirt-guests` suspends running guests at host shutdown and restores them at boot, which on the first reboot raced the seed unit's start ("Domain is already active") and would make a host reboot a RAM save and restore rather than a Talos shutdown and boot.
The seed's start also tolerates losing that race to any other starter.
Seed is a oneshot; bootstrap and apply are `Type = "simple"`, so activation never waits for the guest to answer.
As oneshots they held the first deploys for as long as the guest was unhealthy, past deploy-rs's activation timeout, and magic rollback then reverts a host whose activation completes after the client has stopped waiting.
Apply may run alongside bootstrap, since it waits for the apiserver's `readyz` before applying anything to the cluster.

**Why:** the prototype had the first two but ordered seed after `libvirtd` rather than after `nixvirt`, which races the domain definition.
The third is what the inline-manifests semantics demand: Talos applies seeds once, so the host must own re-application the way k3s owns its manifests directory, and that is also what makes a Cilium or Flux operator bump a NixOS deploy on both distributions.
`apply-config` reboots the guest for changes it cannot apply live; a changed rendered config is the same event as a changed `nixos-rebuild`, with the same blast radius.
Re-applying an unchanged config does not reboot it: on the first guest, two apply runs that pushed the config it had booted with left its uptime level with its qemu process's.

**Alternatives:**

- _`active = true` and let NixVirt start the domain_ — simpler, but NixVirt would start the guest before the seed unit has written the ISO on first activation.
  The seed unit writes a new ISO and renames it over the old one, so a running qemu keeps the inode it opened.
- _Fold apply into seed_ — one unit, but every reactivation would push a config and re-apply manifests even when nothing changed, which defeats "unchanged material leaves the guest alone".

### D8: Secrets live in the all-hosts tier, next to the Flux keys

**Chosen:** the `talosctl gen secrets` bundle for a cluster lives in `secrets/secrets.sops.yaml` under `kubernetes/talos/<cluster>/secrets` as one YAML string, because sops-nix delivers only string leaves and rejects a map at activation, declared through `lib.rbn.get-secret'` with mode `0400`; the Flux age key is the existing `kubernetes/flux/<cluster>/age-key` in the same file.
`.sops.yaml` registers `waypoints-flux` and the `kubernetes/clusters/waypoints\.so/.*\.sops\.yaml` rule with `john`, `lab`, and that key.

**Why:** the bundle is the cluster's root of trust, and the cluster is not a property of one hypervisor; the per-host sops files would tie it to `da-vcx-1`.
The Flux keys set the precedent and sit in the same tier.

**Alternatives:**

- _`secrets/hosts/da-vcx-1.sops.yaml`_ — narrower recipients; the bundle would need re-encryption to move a guest to another host.

### D9: One VLAN per guest cluster, scoped to its site, on a hybrid port

**Chosen:** the catalog VLAN gains an optional `sites` list, and `vlans-for` keeps a VLAN for a datacenter only when `sites` is absent or names it; `talos-waypoints` carries `sites: [da]`.
The MikroTik module gains a `hybrid` port role: `access` names the untagged VLAN (the pvid), `tagged` lists VLANs carried tagged; the bridge-VLAN derivation adds hybrid ports to each listed VLAN's `tagged` set.
Every lab access port on both da relays becomes `{ role = "hybrid", access = "lab", tagged = ["talos-waypoints"] }` for now — four ports, `ether3` and `ether4` on each relay — rather than only the one `da-vcx-1` occupies; the trunk between the relays already carries every VLAN.
Pruning the three that do not need it is a later change, once which port the hypervisor occupies is established (Non-Goals).
No accept rules are needed for the hypervisor's units or for operators on lab, mgmt, or trusted to reach the guest's `50000` and `6443`, because the forward chain is default-accept in that direction and D11 drops only what the guest opens; `fwd_vlans_to_wan` already gives the guest VLAN the internet through the `vlan-cidrs` list.
ZeroTier's managed routes gain the guest VLANs of each datacenter so an operator off-LAN can reach the apiserver.
The route gives overlay members a return path and nothing more: the guest is not a ZeroTier member, and what it could open toward the overlay through the router is dropped by D11.

**Why:** without `sites`, `en-relay01` would run a DHCP server for `10.64.0.0/16` for no reason.
A hybrid role is the smallest change that gives the hypervisor's port a second VLAN without turning the lab VLAN tagged on the host, which would move the uplink's configuration.
Covering all four lab ports means the change does not depend on knowing which one the hypervisor occupies, and a port move does not silently strand the guest; the surplus is inert on ports where nothing sends VLAN-64 frames, and narrowing it later is an edit to three lines.

**Alternatives:**

- _Only the port `da-vcx-1` occupies_ — tightest, and where this ends up; it needs the physical port identified first and breaks if the host is re-cabled.
- _Make the port a trunk_ — the host would need `enp7s0.69` for lab, which is the re-plumbing D3 avoids.
- _VLAN on every relay_ — tidy enough on paper, untidy on the device.

### D10: Operators get a kubeconfig through the hypervisor; the talosconfig stays there

**Chosen:** `just k8s kubeconfig` learns to recognise a cluster whose directory under `kubernetes/clusters/` has no k3s host and instead run `doas talosctl --talosconfig /var/lib/talos/<name>/talosconfig kubeconfig -` over SSH on the hypervisor named in the guest's declaration, writing `~/.kube/config.d/<label>.yaml` with the server at `https://<address>:6443`.
`k9s.nix` needs no change: it derives contexts from the cluster directories.

**Why:** the kubeconfig is what day-to-day work needs; the talosconfig is cluster-root and is only needed for bootstrap, apply, and break-glass, all of which run on the hypervisor.

**Alternatives:**

- _Copy the talosconfig to the workstation_ — convenient for `talosctl dashboard`; one more root credential off-host.
  Available by hand when needed.

### D11: A guest VLAN is isolated at the router, and nothing is forwarded to it from the internet

**Chosen:** the catalog VLAN gains an optional boolean `isolated`, set on `talos-waypoints`, and the Talos aspect asserts that every guest's VLAN carries it.
For each isolated VLAN the MikroTik module's router role adds two filter rules.
A forward drop matches `connection-state=new`, the VLAN's CIDR as source, `dst-address=!<that CIDR>`, and `dst-address-list=rfc1918`, and is ordered first among the forward rules in `ipv4-filter-order`, ahead of `fwd_vlans_to_wan`.
An input drop matches the VLAN's CIDR as source and is ordered after the ICMP accept and ahead of `input_dns_allow`.
The VLAN stays in `vlan-cidrs`, which is what gives it the WAN.
The router holds no dst-nat toward the VLAN; a guest cluster's public exposure is a Cloudflare Tunnel dialled from inside it, which belongs to the cluster tree and not to this change.

**Why:** the forward chain has no drop between VLANs, so without a rule a compromised guest opens connections to every lab host, every homelab LoadBalancer address, the management VLAN, and — through the router's own overlay interface — every ZeroTier member on every port.
The flows a guest cluster needs toward private space are none: images, this repository, the Image Factory, its resolvers, and its tunnel are all on the WAN.
The rule can therefore be total from the first boot instead of derived from observed traffic, and a cluster about to be advertised publicly never runs a day without it.
Matching new connections only is what lets it sit ahead of every accept without breaking replies to what the hypervisor and operators open toward the guest.
The destination is the `rfc1918` list, not an enumeration of VLANs, so a VLAN or site added later is covered without touching the rule; the VLAN's own CIDR is excepted so a future LoadBalancer block inside it stays reachable through the router.
A catalog key, not a name prefix, so that `guest` and `iot` can adopt the same rule later.
The tunnel keeps the house's address out of the DNS of the cluster most likely to be attacked and leaves no inbound rule to get wrong.

**Alternatives:**

- _Wait for the guest's observed flows_ — the earlier position; there are no flows to observe, and adding a drop under a running public cluster is riskier than starting with it.
- _A final drop on the forward chain with explicit inter-VLAN accepts_ — the right end state for the whole network; it changes every VLAN's flows at once on a live router and is not needed to isolate one.
- _Drop only toward the lab CIDR_ — leaves mgmt, trusted, the other site, and the overlay.
- _A separate ZeroTier network for guest clusters_ — the guest is on no ZeroTier network; it reaches the overlay only because the router forwards to it, which a second network does not change.
- _Cilium network policy inside the guest_ — stops a pod, not a node, and is configuration the compromised cluster owns.
- _Share the house's 443 between the homelab and a guest by hostname, or forward a port to the guest_ — NAT is decided before a server name exists, so sharing needs an SNI-reading proxy in front of both clusters, and the only place for one is the homelab gateway, which would then carry every guest request; a plain forward publishes the house's address.

### D12: qemu runs unprivileged, and the domain is written out instead of templated

**Chosen:** the base sets `virtualisation.libvirtd.qemu.runAsRoot = false` for every hypervisor.
The Talos domain is a complete NixVirt domain definition, not `templates.linux` with overrides: `q35`, a host-passthrough CPU, one virtio qcow2 disk, the config drive as a read-only cdrom, the `direct` interface from D3, a serial console, a virtio RNG, and this flake's qemu as emulator.
It defines no graphics, video, sound, input, USB redirection, SPICE channel, or guest-agent channel.
The USB controller and the memory balloon are declared `model = "none"`, because libvirt adds both otherwise.
The live domain on the first guest shows what libvirt still adds that the definition cannot remove: q35's PS/2 mouse and keyboard, which only a `ps2` feature switch would drop and NixVirt's generator has no such element; the chipset's iTCO watchdog with `action='reset'`, which q35 always carries; an `<audio type='none'/>` backend, which is not a device; and the SATA controller and PCIe root ports the cdrom and the virtio devices sit on.
None of them listens on the host, and the guest has no display port.
The disk and the config drive live in the guest's dataset (D13), where libvirt's DAC driver hands them to the qemu account each time the guest starts; the generated machine config and the talosconfig stay in the root-only `/var/lib/talos/<name>/`, which qemu never opens.
At stop libvirt gives the disk back to root but leaves the config drive with the qemu account, as it does every read-only disk; the drive stays `0400` either way, so only root and qemu can read it.
The seed rewrites the config drive on every run by moving a new file into place, so a run while the guest is up leaves a root-owned drive on disk while qemu keeps reading the replaced one; the next start hands the new file over, so the seed never changes the drive's owner itself.

**Why:** the boundary this change sells is qemu, and by default that boundary is a root process presenting a 3D-accelerated display, a sound card, and four USB redirectors to a guest that has no screen.
`recursiveUpdate` can add to the template but cannot take a device out of it, and the definition a Talos node needs is shorter than the overrides would be.
The config drive moves out of the root-only directory because an unprivileged qemu cannot traverse it; what the drive holds is the guest's own PKI, which an attacker inside the guest already has.

**Alternatives:**

- _Keep the template and null the unwanted devices_ — depends on how NixVirt's generator treats a null for each device kind, and still leaves the template's future additions arriving unasked.
- _Leave qemu as root until the Windows guest is revisited_ — no host runs the Windows guest; the cost of the default falls on the one guest that is public.
- _The guest-agent channel for graceful stop_ — kept as the fallback in Risks, added deliberately if ACPI shutdown proves unreliable.

### D13: A guest's disk lives in a dataset reserved to its full size

**Chosen:** the seed unit creates `<images-dataset>/<name>` when it is absent and sets `refreservation` and `refquota` on it to `disk-size` plus one GiB, at creation and on every run.
The disk is `/<images-dataset>/<name>/disk.qcow2`, created only when absent; the config drive sits beside it.
A guest removed from host data leaves its dataset, its reservation, and its disk.

**Why:** the disk is meant to be thick, so that a guest filling it cannot push the pool the homelab's PVCs share into kubelet's disk-pressure threshold.
On ZFS the reservation is the only thing that makes that true (Context), and the quota is what stops the dataset growing past it; the extra GiB covers qcow2's own metadata over a fully written image.
The seed unit creates the dataset because `zfs.datasets` is host data an aspect cannot contribute to, and declaring each guest twice in a host file is what D1 exists to avoid.

**Alternatives:**

- _qcow2 preallocation_ — reserves nothing on a copy-on-write filesystem.
- _A zvol_ — thick by construction, with no margin to choose; it turns the disk into a block device and makes "seed only when absent" a question about a device's contents instead of a file's existence.
- _Sparse, with a quota only_ — bounds the guest, but the pool's free space still moves with the guest's writes.

## Risks / Trade-offs

- **Config drive and `apply-config` size** → inline manifests push the machine config from 11 KB to a few hundred kilobytes.
  Mitigation: measure on the first seed; if apid rejects it, the Flux operator's CRD-heavy chart moves out of inline manifests into the apply unit's `kubectl apply`, leaving only Cilium inline.
  Measured on the first guest: 176,963 bytes, which the config drive carries and `apply-config` accepts, so both charts stay inline.
- **Graceful stop without a guest agent** → `virsh shutdown` sends ACPI.
  Mitigation: verify Talos stops cleanly on the first guest; the fallback is the `qemu-guest-agent` extension, which changes the image and installer references to Image Factory ones, is a one-line pin change plus `update-image`, and adds the agent channel D12 leaves out.
  Measured on the first guest: ACPI shutdown completes in about 12 seconds, so the agent is not added.
- **Isolation rules ordered first on a live router** → a wrong match there drops traffic that every later accept would have passed.
  Mitigation: both rules match only a source inside the guest VLAN, which holds nothing until the guest boots, so they are applied before the hypervisor is deployed and the plan is read for exactly that source on exactly two rules.
- **Unprivileged qemu is host-wide** → the Windows guest's disk ownership, TPM state, and GPU hook were written under root qemu.
  Accepted: no host includes it, and it is re-verified when one does.
- **The reservation leaves the pool at once** → 65 GiB of `warp` is gone when the dataset is created, whatever the guest has written.
  Mitigation: the headroom is checked before the deploy, and a pool that cannot honour it fails the seed unit before the guest starts.
- **The guest cannot reach the homelab's public hostnames** → the hairpin dst-nat turns the house's address into the VIP, which D11 then drops.
  Accepted; Waypoints consumes none of them.
- **Hybrid port change on live ports** → all four lab ports are reconfigured, and RouterOS applies bridge-VLAN membership without a link flap only in the normal case.
  Mitigation: apply per relay with `-target` from a host on neither relay's lab ports, confirm `da-vcx-1` keeps its lab address and the NAS stays reachable after each, and keep the AGENTS.md note on partial applies in mind.
- **Three surplus ports carry the guest VLAN tagged** → VLAN 64 floods to them, and a device cabled to one of them could join the guest VLAN by configuring the tag itself.
  Accepted deliberately for now: the ports are inside the rack, VLAN 64 traffic is a single node's, and untagged lab devices drop the frames.
  The prune (Non-Goals) is what closes it.
- **Chart hashes churn** → every chart bump needs `update-charts`.
  Mitigation: the ratchet fails the build with the recipe name, so a forgotten refresh is a build error, not a silent stale render.
- **`helm template` under Helm 4** → nixpkgs ships Helm 4.3.0; the Talos guide's flags are Helm-3-era.
  Mitigation: the build check exercises the render; if a chart needs Helm 3, `pkgs.kubernetes-helm` is pinned from `pkgs.stable`.
- **FOD realisation needs the network** → a cold cache cannot build without the Image Factory and the chart registries.
  Accepted; it is the same property every fetched source has, and the binary cache covers rebuilds.
- **kubelet and the guest's memory** → see proposal Risks; the aspect sets nothing on the kubelet.

## Migration Plan

1. Extract the libvirt base with unprivileged qemu and move `mk-uuid` and the MAC derivation into `lib.rbn`; make `win11.nix` include the base.
   Evaluate `da-vcx-1` and `da-vcx-2` to confirm nothing changed.
2. Land the schema, the Talos aspect, the base patch, the overlay, `charts.json`, the image pin file, and both recipes; run both recipes; build `da-vcx-1` with the guest declared and confirm the build check and the render run.
3. Generate the `waypoints.so` bundle (`talosctl gen secrets`), add it under `kubernetes/talos/waypoints.so/secrets` in `secrets/secrets.sops.yaml`, register `waypoints-flux` and its rule in `.sops.yaml`, and add the empty cluster tree with its root Kustomization.
4. Add the VLAN with `sites: [da]` and `isolated`, the `sites` filter, the two isolation rules, the `hybrid` role, the four lab-port changes, and the ZeroTier route; `just tofu::plan`, then apply relay01 and relay02 by `-target`.
   The isolation rules are on the router before anything exists on the guest VLAN.
5. Confirm `warp` can honour the reservation, then deploy `da-vcx-1`; watch `talos-seed-talos-waypoints-so`, `talos-bootstrap-…`, and `talos-apply-…`; `talosctl health` from the hypervisor; confirm the node is Ready, Cilium is running, and the FluxInstance reconciles.
6. `just k8s kubeconfig waypoints` from the workstation; `kubectl --context waypoints get nodes`.
   Run the isolation checks from inside the guest before anything else is deployed to it.
7. Lift the seam notes into `bootstrap/AGENTS.md`, the pattern into `modules/system/AGENTS.md`, and the recipient step into `kubernetes/clusters/AGENTS.md`; sweep comments per the root policy.

**Rollback:** remove the guest from host data and redeploy, which undefines the domain, removes the units and the sub-interface, and leaves the dataset, its reservation, and the secrets; `virsh destroy` first if the guest is running.
Revert the tofu change to drop the VLAN, its isolation rules, and the ports' tagged membership.
The secrets and the cluster tree are kept until the dataset is destroyed, which is also what returns the reserved space to the pool.
