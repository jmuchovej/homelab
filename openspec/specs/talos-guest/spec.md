# talos-guest Specification

## Purpose

Defines a Talos guest cluster: a single-node Kubernetes cluster running as a virtual machine on a NixOS hypervisor, declared as host data, isolated from the hypervisor and from every other cluster, and brought from nothing to a Flux-reconciling cluster by the hypervisor's own activation with no manual step.

## Requirements

### Requirement: Guests are declared as host data

A hypervisor SHALL declare its Talos guests as typed data on its host entry, keyed by the guest cluster's domain (for example `waypoints.so`), and SHALL select the behaviour by including one aspect once.
Each guest SHALL carry its own address, VLAN, vCPU count, memory, and disk size, and SHALL NOT require any aspect, module, or host file of its own.
Adding, removing, or resizing a guest SHALL be a change to that host's data only.

#### Scenario: Two guests on one hypervisor

- **WHEN** a host declares two guests with different clusters, VLANs, and sizes and includes the Talos aspect once
- **THEN** the host evaluates and builds, and its libvirt configuration carries two domains whose names, sizes, and VLANs match the two declarations

#### Scenario: Declarations are typed

- **WHEN** a guest declaration omits a required field or gives a field a value of the wrong type
- **THEN** evaluation fails naming the guest and the field, before anything is built

### Requirement: One libvirt per hypervisor

Every aspect that defines a libvirt domain SHALL obtain libvirt through one shared base, so that a hypervisor hosting a Windows guest and any number of Talos guests runs exactly one libvirt daemon and one qemu, both taken from this flake's own nixpkgs rather than from the domain-management library's pinned channel.
On every hypervisor that includes the base, qemu SHALL run as libvirt's unprivileged account and never as root.

#### Scenario: Windows and Talos guests coexist

- **WHEN** a host includes the Windows guest aspect and declares Talos guests
- **THEN** the host evaluates, declares `virtualisation.libvirt` exactly once, and runs the libvirt package of this flake's nixpkgs

#### Scenario: Emulator is this flake's qemu

- **WHEN** a guest's domain definition is inspected
- **THEN** its emulator path is a qemu from this flake's nixpkgs, not from the library's pinned channel

#### Scenario: qemu is not root

- **WHEN** a guest is running and its qemu process is inspected on the hypervisor
- **THEN** the process runs as libvirt's unprivileged account, and the guest's disk image and config drive are owned by that account for as long as the guest runs

### Requirement: Identity is derived and stable

A guest's domain name, UUID, MAC address, and hostname SHALL be derived from its cluster domain, SHALL be identical across rebuilds and reboots of the hypervisor, and SHALL differ between any two clusters.
The MAC address SHALL be in a locally administered range reserved for virtual machines.

#### Scenario: Rebuild preserves identity

- **WHEN** the hypervisor is rebuilt and reactivated with the same guest declaration
- **THEN** the guest's UUID, MAC address, and hostname are unchanged and the running guest is not replaced

#### Scenario: Clusters never collide

- **WHEN** two guests with different cluster domains are declared on any hosts
- **THEN** their domain names, UUIDs, MAC addresses, and hostnames are pairwise distinct

### Requirement: Each guest attaches to its own VLAN

A guest SHALL attach to the VLAN its declaration names, through a sub-interface of the hypervisor's physical uplink, and the hypervisor SHALL hold no address on that VLAN.
Attaching a guest SHALL NOT re-plumb the hypervisor's existing uplink configuration.
A guest SHALL be declarable only on a VLAN the catalog marks as isolated.

#### Scenario: A guest cannot be placed on an open VLAN

- **WHEN** a guest declaration names a VLAN the catalog does not mark as isolated
- **THEN** the hypervisor fails to evaluate, naming the guest and the VLAN

#### Scenario: Guest is reachable on its own VLAN

- **WHEN** the guest has booted
- **THEN** it answers on the declared address from the VLAN's router, from the lab network, and from the management network, and the hypervisor's uplink carries the guest's frames tagged with the declared VLAN

#### Scenario: Hypervisor holds no address on the guest VLAN

- **WHEN** the hypervisor's interfaces are listed
- **THEN** the VLAN sub-interface exists and carries no IP address, and the uplink's own address and routes are unchanged from before the guest was declared

#### Scenario: Control traffic is routed

- **WHEN** the hypervisor's bootstrap or apply step contacts the guest's Talos API
- **THEN** the connection traverses the VLAN's router like any other inter-VLAN traffic, and succeeds only if the router admits the hypervisor's network to that port

### Requirement: A guest's address is declared, never leased

A guest SHALL use the static address its declaration gives it, with its VLAN's router as gateway, so that no DHCP lease or reservation exists for it anywhere.
A guest SHALL resolve names through public resolvers and SHALL NOT use its VLAN's router, or any other homelab resolver, as a nameserver.

#### Scenario: No lease backs the guest

- **WHEN** the router's DHCP leases and static reservations are listed
- **THEN** none names the guest or its address, and the address lies outside every dynamic range on that VLAN

#### Scenario: Address survives a rebuild

- **WHEN** the hypervisor is rebuilt and the guest restarted
- **THEN** the guest holds the same declared address without contacting a DHCP server

#### Scenario: Guest resolves outside the homelab

- **WHEN** the booted guest's resolver configuration is inspected
- **THEN** it names only public resolvers, and neither the VLAN's gateway nor any private address appears in it

### Requirement: Secrets never enter the store

The guest's PKI bundle SHALL come from sops and SHALL be merged into the machine configuration only at activation.
The resulting machine configuration and Talos client configuration SHALL live outside the Nix store, readable by root only; the config drive SHALL live outside it too, readable only by root and the account qemu runs as.
The Nix store SHALL hold only the non-secret base configuration, the rendered seed manifests that carry no secret, and the operating-system image.

#### Scenario: Store carries no key material

- **WHEN** the hypervisor's system closure is searched for the guest's certificate authorities, tokens, or the Flux decryption key
- **THEN** none is found

#### Scenario: Rendered material is root-only

- **WHEN** the rendered machine configuration and the Talos client configuration are inspected on the hypervisor
- **THEN** each is owned by root with no group or world permission

#### Scenario: Config drive is readable only by root and qemu

- **WHEN** the config drive is inspected while the guest runs and again after it is stopped
- **THEN** it carries no group or world permission either time, and its owner is the account qemu runs as while the guest runs and either that account or root once it has stopped

### Requirement: Activation brings a new guest to a reconciling cluster

Activating a hypervisor that declares a guest SHALL, with no manual step, leave that guest running a bootstrapped control plane with the CNI, the Flux operator, a FluxInstance syncing `kubernetes/clusters/<cluster>/flux` from this repository, and the cluster's sops decryption key in place.
The control plane SHALL be bootstrapped exactly once over the guest's lifetime.

#### Scenario: Fresh guest reaches GitOps

- **WHEN** a hypervisor declaring a new guest is deployed from a clean checkout with the guest's secrets in sops
- **THEN** the guest boots, its control plane is bootstrapped, the node becomes Ready, the FluxInstance becomes Ready, and the root Kustomization reconciles `kubernetes/clusters/<cluster>/flux`

#### Scenario: Bootstrap is never repeated

- **WHEN** the hypervisor is activated again, or rebooted, after the cluster exists
- **THEN** no second bootstrap is attempted and the cluster keeps its existing etcd state

### Requirement: Changed material reaches a running guest; unchanged material does not

An activation whose rendered machine configuration or seed manifests differ from what the guest was last given SHALL apply the difference to the running guest.
An activation whose rendered material is unchanged SHALL leave the guest untouched.

#### Scenario: Seed change is applied without re-bootstrap

- **WHEN** a seed manifest or the base machine configuration changes and the hypervisor is activated
- **THEN** the new configuration is applied to the running guest, the changed manifests are applied to the cluster, and etcd is not re-initialised

#### Scenario: Reactivation is harmless

- **WHEN** the hypervisor is activated again with no change to the guest's rendered material
- **THEN** the guest keeps running undisturbed and nothing is re-applied

### Requirement: A guest survives hypervisor restarts

A reboot of the hypervisor SHALL restart the guest with no operator action, and the guest's disk image SHALL be created only when absent, never recreated over an existing one.

#### Scenario: Hypervisor reboot restarts the guest

- **WHEN** the hypervisor reboots
- **THEN** the guest is started again during boot without operator action, and the cluster resumes with its state intact

#### Scenario: An existing disk is never overwritten

- **WHEN** a guest's disk image already exists and the hypervisor is activated or rebooted
- **THEN** the image is left as it is and no operating-system image is written over it

### Requirement: A guest's disk is reserved in full

A guest's disk image SHALL live in a ZFS dataset of its own whose reservation and quota cover the disk's declared size, so that nothing the guest writes changes the pool's free space once the dataset exists.
The hypervisor SHALL refuse to start a guest whose dataset the pool cannot reserve.

#### Scenario: Guest writes do not move the pool

- **WHEN** the guest writes several GiB to its disk
- **THEN** the pool's available space is the same before and after

#### Scenario: Pool cannot honour the reservation

- **WHEN** a guest is declared on a hypervisor whose pool has less free space than the guest's disk size
- **THEN** the seed step fails naming the dataset, the guest is not started, and nothing already on the pool is affected

### Requirement: A guest is isolated

A guest SHALL have access to nothing on the hypervisor beyond the virtual disks the hypervisor attaches to it: no hypervisor filesystem, no lab storage mount, no secret other than its own PKI and its own cluster's Flux key, and no credential for any other cluster or host.
The guest cluster SHALL hold its own Flux decryption key, distinct from every other cluster's.

#### Scenario: Compromise is bounded

- **WHEN** arbitrary code runs as cluster-admin inside the guest
- **THEN** it reaches no hypervisor file, no NFS export, no other cluster's secrets, and no private address outside the guest's own VLAN

#### Scenario: Flux keys are per cluster

- **WHEN** the recipients of `kubernetes/clusters/<cluster>/` sops files are inspected
- **THEN** the guest cluster's key appears only on its own cluster's files, and no other cluster's key can decrypt them

### Requirement: A guest's machine is minimal

The guest's virtual machine SHALL present only the devices the guest needs — its disk, its config drive, one network interface, a serial console, and an entropy source — and SHALL NOT present a display, a 3D-accelerated video device, a sound device, or USB redirection.

#### Scenario: Domain carries only what the guest needs

- **WHEN** the guest's domain definition is inspected
- **THEN** its devices are one virtio disk, one read-only config drive, one network interface, a serial console, and an entropy source, and it defines no graphics, video, sound, or USB redirection device

### Requirement: A guest cluster consumes no homelab service

A guest cluster SHALL NOT be enrolled in the homelab's identity provider.
Storage SHALL reach a guest only as a virtual disk the hypervisor attaches, never as a network filesystem exported by a lab host.

#### Scenario: Guest cluster is absent from the identity provider

- **WHEN** the homelab identity provider's applications, outposts, and service connections are listed
- **THEN** none names the guest cluster, and the guest's apiserver trusts no token that provider issues

#### Scenario: No export admits a guest VLAN

- **WHEN** the NFS exports of every lab host are listed
- **THEN** none admits an address inside a guest cluster's VLAN

### Requirement: A guest VLAN cannot open connections into private networks

The router SHALL drop every new connection from an isolated VLAN to a private address outside that VLAN, ahead of any rule that would accept it, and SHALL answer nothing sent to itself from that VLAN except ICMP.
Connections opened toward the guest from the hypervisor, the lab, the management network, and operators SHALL keep working, as SHALL the guest's own connections to the internet.

#### Scenario: Guest cannot reach the homelab

- **WHEN** a process on the guest's host network opens connections to the hypervisor's lab address on SSH, the apiserver, and the kubelet, to the NAS on NFS, to the homelab ingress address on 443, to another homelab LoadBalancer address, to a management-VLAN address, and to the ZeroTier overlay address of a host at each site
- **THEN** every attempt fails, and the router's isolation rule has counted the packets

#### Scenario: The house's public address is no way round

- **WHEN** a process in the guest connects to the house's public address on 80 or 443
- **THEN** the connection does not reach the homelab ingress

#### Scenario: Router answers a guest VLAN with ICMP only

- **WHEN** the guest pings its gateway and then sends it a DNS query
- **THEN** the ping is answered and the query is not

#### Scenario: Flows opened toward the guest are unaffected

- **WHEN** the hypervisor's apply step, an operator on the lab or management network, and an operator on ZeroTier contact the guest's Talos API or apiserver
- **THEN** each connection succeeds

#### Scenario: Guest reaches the internet

- **WHEN** the guest pulls a container image and Flux fetches this repository
- **THEN** both succeed

### Requirement: The router forwards nothing from the internet to a guest

The router SHALL hold no destination-NAT rule whose target lies in a guest cluster's VLAN.
A guest cluster's public exposure SHALL be a tunnel dialled outbound from inside the guest.

#### Scenario: No port-forward names a guest VLAN

- **WHEN** the router's NAT rules are listed after a guest VLAN is added
- **THEN** none has a target address inside a guest VLAN, and the rules forwarding 80 and 443 to the homelab ingress are unchanged

### Requirement: Operators reach the guest through the hypervisor

The repository's kubeconfig recipe SHALL fetch a guest cluster's kubeconfig through its hypervisor, naming the context after the first label of the cluster domain, and the Talos client configuration SHALL stay on the hypervisor.
Adding a guest cluster's directory under `kubernetes/clusters/` SHALL be sufficient for the operator tooling to know the context.

#### Scenario: Kubeconfig for a guest

- **WHEN** the kubeconfig recipe is run for the guest cluster
- **THEN** a per-cluster kubeconfig is written with a context named after the cluster's first label, and `kubectl --context <label> get nodes` lists the guest as Ready

#### Scenario: Talos client stays on the hypervisor

- **WHEN** an operator's workstation is inspected after the recipe runs
- **THEN** it holds the kubeconfig and no Talos client configuration or Talos CA key

### Requirement: Removing a guest keeps its data

Dropping a guest from a host's data SHALL remove its domain definition, its units, and its VLAN sub-interface on the next activation, and SHALL NOT delete its dataset, its disk image, or its secrets.

#### Scenario: Guest removed from host data

- **WHEN** a guest's declaration is removed and the hypervisor is activated
- **THEN** the guest is no longer defined or running, its dataset and the disk image in it still exist with the reservation intact, and its sops entries are untouched
