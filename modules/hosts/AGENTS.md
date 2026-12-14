---
paths:
  - "modules/hosts/**"
---

# hosts/ — machines

One directory per host: `hosts/<name>/<name>.nix` + `facter.json` (hardware report, included as `(den.aspects.facter ./facter.json)` in the host's own `includes`).
Host names are `<datacenter>-<node>` (`da-vcx-1`) — `datacenter`/`nodename` are parsed from the name by the schema, so the name is load-bearing.
The one host outside this directory is the installer image, `bootstrap`, defined in `bootstrap/nix/iso.nix` (see `bootstrap/AGENTS.md`); it is a scaffolding host, not a machine, and `nix-builders.nix` excludes it by name.

Each host file has two halves:

1. **`den.hosts.<system>.<name> = { … }`** — schema data: per-service knobs (`authentik.enable`, `s3.buckets`, `nfs.mounts`, `persistence.*`, model lists…).
   This is _data_, read by service aspects as `host.*`.
2. **`den.aspects.<name>`** — behavior: `includes` (a suite + hardware leaf aspects + selected networking backends + services) and a small `nixos` block for host-anchored facts (`networking.hostId`, `boot.zfs.extraPools`, `system.stateVersion` — never bump stateVersion casually).

Host configuration never travels through `provides.to-users`.
A user who sits on several hosts (`lab` is on every server) is one entity to den, so what one host hands it reaches every host that user is on.
Routing each host's facter report that way made den (0.20 onward) see the hosts' `nixos` merges feeding each other, and every NixOS host failed with "delivery-edge cycle".

Commented-out entries in `includes` are **deliberate toggles** (services paused or awaiting migration) — do not "clean them up", and do not enable them without cause.
User membership on a host is declared from the user's file, not here (`users/AGENTS.md`).
