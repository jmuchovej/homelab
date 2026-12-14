# Talos guest clusters on NixOS hypervisors

## Why

The second-tier Kubernetes clusters (`waypoints.so` first, `fare.fyi` after it) need to run on the same hardware as the homelab cluster without sharing a trust boundary with it, and `modules/system/virtualization/talos.nix` was written for exactly that.
It has never been evaluated against a host, and reading it against the pinned NixVirt, nixpkgs, and talosctl shows it cannot boot one guest and cannot be included twice; this change replaces it with an aspect that hosts any number of independently sized guests from typed host data, and proves it with `waypoints.so`.

## What this is — and what it is not

Six findings bound the change.
Each was verified by evaluation or by running the tool, not recalled.

**Two guests cannot coexist.**
Every instance of the prototype's parametric functor does its own `imports = [ inputs.nixvirt.nixosModules.default ]`, and the NixOS module system keys anonymous modules by their parent, so two instances declare `virtualisation.libvirt.enable` twice and evaluation fails with "already declared".
A two-module evaluation against the pinned nixpkgs and NixVirt reproduces it.
The libvirt plumbing must be included exactly once, from a shared base that the Windows aspect uses too.

**The PKI merge is invalid, so the prototype's build check fails on first use.**
`talosctl machineconfig patch base -p @secrets.yaml` rejects the output of `talosctl gen secrets` outright: that file is a secrets bundle (`certs`, `trustdinfo`, `secrets`), not a machine-config fragment, and the decoder reports unknown keys.
The working route is `talosctl gen config <cluster> <endpoint> --with-secrets <bundle> --config-patch @base.yaml --output-types controlplane,talosconfig`, which also emits the talosconfig the prototype never produced and which `talosctl bootstrap` cannot run without.

**Nothing is bootable.**
The domain receives an empty qcow2 and a cidata ISO; the cidata ISO carries configuration, not an operating system.
The Image Factory publishes a nocloud disk image for the pinned installer version under the vanilla schematic that `talosctl gen config` prints as its own default, and it has to be written into the qcow2 before the first boot.

**The seed patch holds a secret, and Talos never updates inline manifests.**
The Flux `sops-age` Secret is part of what seeds the guest, so the inline-manifests patch cannot be a store file the way the prototype writes it; it goes through `sops.templates` like `flux-agekey.yaml` already does for k3s.
Talos documents that inline manifests only ever create missing resources, so unlike k3s's manifests directory a changed seed is not re-applied by the guest.
Keeping "the CNI and Flux are NixOS-managed" true on both distributions needs a host-side unit that applies configuration and seed changes to a running guest.

**The shared Cilium values are k3s-shaped.**
`cilium-values.yaml` reaches the apiserver at `127.0.0.1:6443`, which is the k3s supervisor; a Talos node reaches it through KubePrism at `localhost:7445`, and the Talos guide adds cgroup and capability settings on top.
This is the per-distribution split that `bootstrap/AGENTS.md` said to make only once a Talos consumer existed.

**NixVirt pins nixos-24.11.**
`virtualisation.libvirtd.package` and the emulator path baked into every domain XML default to NixVirt's libvirt 10.9 and qemu 9.1, while this flake's nixpkgs ships 12.7 and 11.1.
The base aspect sets both explicitly, so the hypervisor runs one libvirt and one qemu.

A seventh finding is a tooling detail with a one-line fix: the talosctl in nixpkgs is 1.14 and emits a `HostnameConfig` document whose `auto` mode conflicts with `machine.network.hostname` in the base, so the aspect replaces that document with one that carries the guest's hostname.

## What Changes

- **New `<rbn/system/virtualization/libvirt>`**, the shared base: the NixVirt import, `virtualisation.libvirt.enable`, libvirt and qemu pinned to this flake's nixpkgs, qemu running as libvirt's unprivileged account instead of root, the operator group, and host-schema options naming the hypervisor's physical uplink and the ZFS dataset that holds guest images.
  `<rbn/system/virtualization/win11>` includes it and drops its own import; nothing else about the Windows aspect changes, and it is not re-verified under unprivileged qemu (Risks).
- **`<rbn/system/virtualization/talos>` becomes a plain aspect over host data.**
  A host declares `talos.guests.<cluster> = { address, vlan, vcpus, memory, disk-size, … }` in its `den.hosts` half and includes the aspect once; the aspect derives each guest's name, UUID, and MAC from the cluster name, declares the VLAN sub-interface on the uplink, and renders one domain, one sops secret, one build check, and three units per guest: seed (`gen config` with the PKI from sops, the cidata ISO, the disk from the nocloud image in a dataset reserved to the disk's full size), bootstrap (etcd, once), and apply (configuration and seed manifests, on change).
  The domain is written out in full instead of taken from NixVirt's Linux template, and carries only a disk, the config drive, one network interface, a serial console, and an entropy source.
  The functor, the `machineconfig patch` flow, and its build check are removed.
- **The bootstrap seam grows its Talos half.**
  `bootstrap/talos/machineconfig.yaml` becomes a `gen config` patch with a static network block, public resolvers, and no hostname; the build check runs `gen secrets`, `gen config`, and `validate`.
  The nocloud image is a fixed-output fetch whose URL and hash sit beside the installer pin, refreshed by a `just bootstrap talos` recipe.
  `bootstrap/kubernetes/` gains a Talos values overlay over `cilium-values.yaml`, chart tarball hashes for Cilium and the Flux operator refreshed by a `just bootstrap k8s` recipe and ratcheted against the HelmChart CRs' versions at build time, and a build-time `helm template` render whose output is validated with kubeconform and becomes the guest's inline manifests alongside the FluxInstance and the `sops-age` Secret.
- **One VLAN per guest cluster.**
  `topology.toml` gains the `talos-waypoints` VLAN (id 64, `10.64.0.0/16`, gateway `10.64.0.1`) with DHCP ranges that exclude the node address and a future LoadBalancer block, and a `sites` list so it lands only on the da relays; the MikroTik module gains a `hybrid` port role carrying one VLAN untagged and others tagged, and every lab access port on both da relays becomes hybrid on lab plus `talos-waypoints`, which is wider than needed and pruned later (Non-goals).
  The guest has a static address in its machine config, selected by its deterministic MAC, so no reservation exists to drift.
- **A guest VLAN is isolated at the router.**
  The catalog gains an `isolated` key, set on `talos-waypoints`: the router drops every new connection from an isolated VLAN to a private address outside it, ahead of every forward accept, and answers nothing from it but ICMP.
  The forward chain has no inter-VLAN drop of its own, and the existing `vlan-cidrs` rules would otherwise admit the guest to the homelab ingress VIP.
  Connections opened toward the guest from the hypervisor, the lab, mgmt, and operators need no rule, because their replies are established traffic.
- **Secrets for the first guest.**
  A `talosctl gen secrets` bundle for `waypoints.so` lands in `secrets/secrets.sops.yaml` under `kubernetes/talos/waypoints.so/secrets`, beside the Flux age key that already exists there; `.sops.yaml` gains the `waypoints-flux` recipient and the creation rule for `kubernetes/clusters/waypoints.so/`.
- **A minimal cluster tree for `waypoints.so`.**
  `kubernetes/clusters/waypoints.so/` gets the root Kustomization with its own substitutions and an empty app selection, so Flux reconciles to green and the `waypoints` kubectl context appears by construction; `just k8s kubeconfig` learns to fetch a Talos guest's kubeconfig through the hypervisor.
- **`da-vcx-1` hosts the first guest**: four vCPUs, eight GiB, a 64 GiB qcow2 in its own dataset under `warp/vms`, reserved in full.

## Capabilities

### New Capabilities

- `talos-guest`: what a Talos guest cluster is on a NixOS hypervisor — how a host declares any number of them, how each one's identity, address, and storage are derived, what it may and may not share with the hypervisor, how it is seeded, bootstrapped, and kept in sync from the host, how it attaches to the network, and how an operator reaches it.

### Modified Capabilities

- `bootstrap`: the "Talos machine-config base" requirement changes from a merge-with-PKI model to a `gen config` patch, and new requirements cover the hostname set by a replacement `HostnameConfig` document with public resolvers as nameservers, generation at activation, and the image pinned with a hash; the "Kubernetes cluster seeds from NixOS until Flux syncs" requirement extends to Talos guests, and new requirements add the Talos values overlay and the chart-hash ratchet; the "Root just entry point" requirement's recipe lists gain the image and chart refreshes.

## Impact

**Affected systems**

- `modules/system/virtualization/` — `libvirt.nix` new, `talos.nix` rewritten, `win11.nix` loses one line and gains one include.
- `modules/hosts/da-vcx-1/da-vcx-1.nix` — the uplink and the guest declaration, one include.
- `bootstrap/talos/` — machine-config base, image pin and hash, justfile recipe; `bootstrap/kubernetes/` — values overlay, chart hashes, justfile recipe, build check.
- `secrets/secrets.sops.yaml`, `.sops.yaml` — one secret, one recipient, one rule.
- `topology.toml`, `topology.schema.json`, `tofu/mikrotik/{main,bridge,firewall,dhcp}.tofu`, `tofu/da.mikrotik.tofu` — the VLAN and its `sites` and `isolated` keys, the port role, the isolation rules.
- `kubernetes/clusters/waypoints.so/`, `kubernetes/justfile`.
- `bootstrap/AGENTS.md`, `modules/system/AGENTS.md`, `kubernetes/clusters/AGENTS.md`, `tofu/AGENTS.md` — the seam, the pattern, the recipient step and the guest-cluster boundary, the `isolated` key.

**Dependencies this deliberately avoids**

- **No bridge over the hypervisor's lab NIC.**
  The guest rides a VLAN sub-interface through macvtap, so the interface that carries k3s, Cilium's native routing, BGP, and dnsmasq is never re-plumbed, and host-to-guest traffic goes through the router like any other inter-VLAN flow.
- **No DHCP for guests.**
  The address is machine-config state derived from host data; the router only has to keep its dynamic range clear of it.
- **No Flux ownership of Cilium in the guest.**
  Cilium is NixOS-managed on both distributions; the apply unit is the Talos analogue of k3s re-reading its manifests directory.
- **Nothing of the homelab's that a guest cluster consumes.**
  The guest resolves through public resolvers, not the router, whose resolver forwards to the homelab's; it is not enrolled in the homelab's authentik; and it mounts no NFS export.
- **No inbound path from the internet through the router.**
  A guest cluster's public exposure is a Cloudflare Tunnel dialled from inside it, so the router holds no dst-nat toward a guest VLAN and the homelab's 80 and 443 forwards are untouched.
- **No network at build time outside fixed-output fetches**, and none at activation beyond what k3s already needs.

**Risks**

- **`warp` capacity.**
  The pool backing the k8s PVCs was at 89 % in July with two Windows images on it, and the pool's ZFS free space is what kubelet reads as disk pressure.
  The guest's dataset reserves the disk's full size when it is created, so nothing the guest writes afterwards moves that free space; the cost is that 65 GiB leaves the pool at once, and the seed unit fails if the pool cannot honour it.
- **kubelet does not see the guest's memory.**
  Eight GiB pinned to a VM is invisible to the eviction thresholds; the host's `evictionHard` is the only guard, and a tighter `systemReserved` is the lever if it bites.
- **Graceful stop.**
  The vanilla schematic has no qemu guest agent, so `virsh shutdown` relies on Talos honouring ACPI; verified on the first guest, with the guest-agent extension as the fallback, which moves the image and installer references to Image Factory ones and puts back the one host–guest channel the domain otherwise omits.
- **Unprivileged qemu is host-wide.**
  `runAsRoot = false` applies to every domain on a hypervisor; the Windows guest's disk ownership, TPM state, and GPU hook were written under root qemu and are not re-verified here, because no host currently includes it.
- **Isolation also closes the hairpin.**
  A guest pod calling a homelab hostname that resolves to the house's public address is dst-natted to the VIP and then dropped, so a guest cluster reaches none of the homelab's public services from inside the house.
  Accepted: Waypoints consumes none.
- **Apply can reboot.**
  `talosctl apply-config` reboots the guest for changes Talos cannot apply live; the unit runs only on content change, which is the same blast radius a `nixos-rebuild` has on the hypervisor itself.
- **Version skew.**
  nixpkgs ships talosctl 1.14 against an installer pinned at 1.13.7; the generator is told the target version, and Talos supports a client one minor ahead.
  The pin bump to 1.14 is its own commit, after the first guest proves the path.
- **Cold-cache builds need the Image Factory and the chart repositories reachable** to realise the fixed-output fetches; a warm cache or the binary cache covers the common case.

**Non-goals**

- **Waypoints' application content, its Cloudflare Tunnel, its 1Password Connect credentials, and its Flux sops bootstrap** beyond the recipient; the cluster tree lands empty and green.
  When they arrive, every credential the cluster holds is scoped to Waypoints alone: its own 1Password vault, and Cloudflare tokens limited to its own zone.
- **LoadBalancer addresses for the guest cluster.**
  BGP peering from the guest to the router is a tofu change of its own; the VLAN's DHCP ranges already leave the block free.
  When it is made, the guest's peer gets a routing filter chain of its own scoped to its own block, and never the `k8s` template, whose filter admits the homelab's pool.
- **Bulk storage for a guest.**
  Data that outgrows the system disk arrives as a second virtual disk whose image the hypervisor holds on its NAS-backed mount, so the guest sees a block device and never an export.
  The schema field, the Talos volume configuration, and the guest's behaviour while the NAS is away are a change of their own.
- **Isolating the VLANs that already exist.**
  `guest` and `iot` stay as open toward the lab as the forward chain's default leaves them; the `isolated` key is there for them to adopt, and this change sets it on the guest-cluster VLAN only.
- **Pruning the hybrid ports to the one the hypervisor occupies.**
  All four lab access ports carry the guest VLAN tagged for now, so the change does not depend on identifying the physical port and a re-cabling does not strand the guest; narrowing it to one port is a three-line tofu change once that port is established.
- **Multi-node clusters, GPU passthrough into a guest, and guests on `en-t65-1`**, whose VT-d is off in firmware.
- **`fare.fyi`.**
  Once this lands it is a second entry in host data, a second secret, and a second VLAN in tofu.
- **A Kubernetes-schema ratchet for Talos.**
  The k3s one measures the k3s package; Talos bundles its own Kubernetes and nothing in the seed tree is Talos-version-specific yet.
