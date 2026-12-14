---
paths:
  - "modules/system/**"
---

# system/ — platform plumbing

Aspects under `rbn.system._.<name>`: boot, networking, hardware, nix itself, fonts, homebrew, dock, environment, filesystems, security, time, virtualization.
These are infrastructure — selected by suites and hosts, not by users.

## The variant-selection pattern

When a concern has interchangeable backends, the base aspect carries shared config and each backend is a sub-aspect; the **host** picks exactly one:

- `networking/` → base + `dns/{dnsmasq,resolved}` + `manager/{networkd,networkmanager}`; host includes e.g. `<rbn/system/networking/dns/dnsmasq>`.
- `boot` → base + `<rbn/system/boot/graphical>`.
- `hardware/` → leaf aspects per component: `cpu/intel`, `gpu/nvidia`, `storage/{ssd,btrfs,zfs,zfs/managed}` — hosts compose what matches their metal.

Small always-on tweaks ride as `provides` on the base aspect (`networking.provides.{static,wol}`).

## DNS upstreams

A host's resolver upstreams are literals from `topology.toml` (its datacenter's lab relay, then Quad9), read the way `time.nix` reads its NTP server, never discovered from the routing table at boot.
Discovery ran before NetworkManager had a default route, since `NetworkManager-wait-online` is disabled, and failed; dnsmasq `Requires=` the discovery chain, so it never started, and the host had no DNS until someone restarted the chain by hand.

## Virtualization

- `<rbn/system/virtualization/libvirt>` is the only place NixVirt's module is imported and the only place a hypervisor's libvirt and qemu are chosen: this flake's `pkgs.libvirt` as the daemon (`virtualisation.libvirtd.package`), with every domain's `devices.emulator` set to `virtualisation.libvirtd.qemu.package`.
  `virtualisation.libvirt.package` stays at NixVirt's own libvirt: it only feeds NixVirt's activation helper, a client whose Python bindings come from NixVirt's pinned channel and fail to build against a newer libvirt.
  Every aspect that defines a domain includes it instead of importing NixVirt itself, because a second import fails with "option `virtualisation.libvirt.enable` is already declared".
  It also carries the `operator` group membership and the `virtualization.uplink` and `virtualization.images-dataset` host schema.
- `libvirt-guests` only stops guests (`onShutdown = "shutdown"`, an ACPI shutdown) and never starts them (`onBoot = "ignore"`); each guest aspect starts its own.
  The defaults suspend running guests at host shutdown and restore them at boot, which raced the Talos seed unit's start and turns a host reboot into a RAM save and restore.
- qemu runs as libvirt's unprivileged account on every hypervisor (`runAsRoot = false`).
  The Windows guest's disk ownership, TPM state, and GPU hook were written under root qemu and are unverified under it; re-verify them when a host includes it.
- Talos guests are host data, `talos.guests.<cluster>`, read by `<rbn/system/virtualization/talos>`, which a host includes once; adding a guest never edits the aspect.
  A guest must sit on a `topology.toml` VLAN marked `isolated`, and the aspect asserts it.
  A guest that fails an assertion contributes no config at all, so the assertion reports instead of an option-type error from half-built config.
- The Talos domain is written out in full, not taken from `templates.linux`: `recursiveUpdate` can add to a template but cannot remove the SPICE display, 3D video, sound, USB redirection, and guest-agent channel it brings.
  It is declared `active = null`, `restart = false`, because NixVirt's `active = false` destroys a running domain every time `nixvirt.service` runs.
- A guest attaches through macvtap on a tagged sub-interface of the uplink, never a bridge over the uplink, so the interface carrying k3s, Cilium, and BGP is never re-plumbed.
  The hypervisor holds no address on the guest VLAN; its own traffic to the guest goes through the router like anyone else's.
  NixOS's `<uplink>.<id>-netdev` unit deletes and recreates the sub-interface whenever it restarts, and that silently destroys a running guest's macvtap, leaving the guest up with a dead NIC.
  The aspect therefore sets `restartIfChanged = false` on it; a changed definition, which any nixpkgs bump produces through the unit's `PATH`, takes effect at the next boot.
  If the interface is ever recreated by hand, restart the guest.
  A hypervisor that is also a k3s node depends on Cilium letting tagged frames through (`bpf.vlanBypass`, see `bootstrap/AGENTS.md`).
- Each guest's disk and config drive live in a dataset `<images-dataset>/<name>`, reserved in full (`refreservation` and `refquota` of the disk size plus 1 GiB).
  On ZFS the reservation, not qcow2 preallocation, is what stops guest writes from moving the pool's free space and kubelet's disk-pressure reading with it.
  The seed unit creates the dataset because `zfs.datasets` is host data an aspect cannot add to; removing a guest never destroys it.
- Three units per guest: `talos-seed-<name>` (dataset, disk when absent, `gen config`, config drive, start), `talos-bootstrap-<name>` (etcd, once), and `talos-apply-<name>` (`apply-config` and the seed manifests, on change).
  Talos creates inline manifests once and never updates them, so the apply unit is the Talos analogue of k3s re-reading its manifests directory.
  The age key is the one secret in the seeds; it exists only after sops runs, so the seed unit appends it to the otherwise store-built inline-manifests patch.
  A unit's script and `restartTriggers` must reach repo files only through content-addressed store paths (a path literal interpolated, `writeText`, a derivation), never a string built from `inputs.self`: that string is the store path of the whole repo snapshot, which changes with every commit, and as an apply trigger it re-ran `apply-config` on every deploy.
- Only the seed is a oneshot, because activation waits for oneshots to finish and it is quick.
  Bootstrap and apply are `Type = "simple"`: they loop until the guest answers, and in the activation path that held deploys for as long as the guest was unhealthy.
  deploy-rs then hit its activation timeout, and magic rollback reverts a host whose activation finished after the client stopped waiting.
  Apply may run alongside bootstrap, because it waits for the apiserver's `readyz` itself.

## Darwin specifics (carried from the pre-den tree — still true)

- `defaults`-based settings often need a process restart to apply: activation scripts `killall Dock` / `killall SystemUIServer` after writing dock/menubar defaults.
- Finder uses opaque four-char codes: view styles `icnv`/`Nlsv`/`clmv`/`Flwv` (`FXPreferredViewStyle`), search scopes `SCev`/`SCcf`/`SCsp` (`FXDefaultSearchScope`).
- Homebrew prefix is architecture-dependent: `/opt/homebrew` (Apple Silicon) vs `/usr/local` (Intel) — guard path-dependent config on `pkgs.stdenv.hostPlatform.isAarch64`.
- `duti` sets default handlers declaratively from activation scripts (e.g. `duti -s org.mozilla.firefox public.html all`).

## Dock

`dock.nix` owns three things: `den.reservedKeys = [ "dock" ]`, the `user.dock` schema, and the darwin builder.
Reserving the key is what makes `dock.{key,source,path}` on a program aspect plain data — den's `aspectKeyType` passes a reserved key through untouched, where any other freeform key is wrapped as class content and unreadable from the tree.
The builder collects `dock` from every node of `user.aspects`, resolves each entry's `source` to a directory, and emits `system.defaults.dock.persistent-apps`:

| `source`      | directory                                                                       |
| ------------- | ------------------------------------------------------------------------------- |
| `hm`          | `~/Applications/Home Manager Apps`                                              |
| `brew`        | `~/Applications` — `homebrew.caskArgs.appdir` in `homebrew.nix` puts casks here |
| `user-apps`   | `~/Applications`                                                                |
| `root-apps`   | `/Applications`                                                                 |
| `nix-apps`    | `/Applications/Nix Apps`                                                        |
| `system-apps` | `/System/Applications`                                                          |

`user.aspects` is read inside the `macos` class body, the one place den guarantees the resolved tree is frozen; deciding `includes` from it recurses.
Linux desktops are not handled yet — `source` is the hook for that: same keys, a per-platform directory map.
What programs declare and how users lay groups out are `programs/AGENTS.md` and `users/AGENTS.md`.
The builder's unit test (`flake.tests.system.dock`) shares the schema and aspect through a `let` instead of importing the file, for the same reason `classes/aliases.nix` does.

## Fonts

Fonts are a system concern (`system/fonts`), consumed by both theming and individual apps — don't declare fonts per-program.
