---
paths:
  - "modules/classes/**"
---

# classes/ — cross-cutting host/user behaviors

Not aspects but **den schema/forwarding machinery** — behaviors that key off host/user metadata rather than being included by name:

- `roles.nix` — role-based dispatch: forwards each role in `host.roles ∩ user.roles` as a class to the host's real class.
  A role applies only when BOTH the host offers it and the user holds it.
- `persistence.nix` — impermanence wiring, driven by `host.persistence.*` schema (device, extra-directories/files).
- `policies.nix` — the `host.desktop` flag and the `rbn-policies.when-desktop` policy that gates on it.
  Desktop-only content for one platform is a platform-guarded key (`hm-linux`, `macos`) inside the `when-desktop` gate, not a combined platform-and-desktop policy.
  A repo-wide gate (one rule hiding every GUI aspect on servers) was tried and does not work in den: a subtree-scoped `meta.handleWith` constraint from the host never reaches its users' trees, and a `.global` one filters other hosts too, so each aspect carries its own gate.

Add here only when behavior must span many aspects based on metadata; if it can be a normal included aspect, it belongs in the other directories.
