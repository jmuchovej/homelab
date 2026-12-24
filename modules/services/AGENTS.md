---
paths:
  - "modules/services/**"
---

# services/ — system daemons

One aspect per service: `rbn.services._.<name>`, referenced as `<rbn/services/<name>>`.
A service is _selected_ by a host (listed in that host's `includes`) — never self-enabling.

## Shape

- **Single `<name>.nix`** for most services.
  **A directory** when the service ships extra assets (`authentik/tofu-service-account.yaml`) or has genuine sub-aspects (`kubernetes/`, `local-llms/` → `<rbn/services/local-llms/ollama>`).
- **Per-host knobs** go through `den.schema.host`, colocated in the service file (cross-service flags like `tailscale.enable` live in `../schema.nix`).
  Hosts set them in `den.hosts.<system>.<name>` (see `hosts/AGENTS.md`); the aspect reads `host.<service>.*`.
- **Config style**: `lib.mkMerge` of secret blocks + the actual config; helpers from `lib.rbn` (`enabled`, `get-secret`/`get-secret'`, `merge-deep`, and the mesh trio `with-consul`, `mk-traefik-service`, `mk-healthcheck` for anything behind the service mesh).

## Secrets

`get-secret' config "<svc>/<key>"` declares the sops secret; compose env files with `sops.templates."<svc>/env"` + `config.sops.placeholder.*` (see `authentik.nix` for the full pattern).
Declare explicit `owner`/`mode` on secrets, and prefer systemd `LoadCredential` over paths in env/args where the unit supports it.

## Directory logins (`ldap.nix`, `opkssh.nix`)

authentik users reach a host through two aspects: `<rbn/services/ldap>` gives them an identity, and `<rbn/services/opkssh>`, which includes it, lets them sign in over SSH.
SSH is the only surface on which a directory user can authenticate; console login is not offered.

- **SSSD resolves identities and authenticates no one.**
  sshd is publickey-only and escalation is passwordless, so nothing on a host needs to check a directory password, and `auth_provider = none` means a password typed for a directory user fails locally without reaching authentik.
  `enumerate` stays on because the NAS provisions homes from `getent passwd`.
- **`host.login.groups` is enforced twice, from the one list.**
  The opkssh policy plugin checks it against the token's `groups` claim at sign-in.
  SSSD's `ldap_access_filter` checks it again in PAM `account` (`sssdStrictAccess`), and that second layer is what refuses a removed or deactivated user whose 24-hour key has not expired.
  `host.login.escalation-groups` gets a `nopass` rule for doas and the equivalent for sudo, so the behavior survives a host switching between them.
- **The policy plugin (`_opkssh-policy.nix`) is the only thing that stops one directory user signing in as another.**
  It allows a login only when the token's issuer and audience are this deployment's, the requested account equals the token's `sub`, that account is not declared in `users.users` and has a uid of at least 1000, and the token carries one of the host's groups.
  opkssh ORs every policy source, so `services.opkssh.authorizations` stays empty: an `auth_id` line matching a group would let any member assume any account.
  A user's own `~/.opk/auth_id` is read through `sudo -n opkssh readhome`, which fails here twice over: sshd's `PATH` holds no `sudo`, and the verify account has no escalation rule; never give it one.
- **The login hosts read no key from a home directory.**
  sshd tries the authorized-keys files before it runs `opkssh verify`, so a key in `~/.ssh/authorized_keys` would be accepted with no authentik sign-in, no second factor, and no check of the token's groups.
  `authorizedKeysInHomedir = false` leaves only `/etc/ssh/authorized_keys.d/%u`, which Nix alone writes; that same ordering is why `lab`'s declared key is accepted without opkssh ever starting.
- **opkssh is wrapped to put `stat` on its `PATH`.**
  It checks the owner of `/etc/opk/config.yml` and of every plugin file by running `stat`, and sshd starts `AuthorizedKeysCommand` with a fixed `PATH` that holds none on NixOS.
  Unwrapped, the config (and with it the key cache) is ignored and every plugin is refused, which denies every directory user with nothing but a line in `/var/log/opkssh.log`.
- **The signing-key cache's fallback equals the key lifetime (24h).**
  authentik runs at one site, so without the cache its outage locks directory users out of every host while their keys are still valid.
  Past 24 hours every key has expired and a new one needs authentik anyway, so a longer fallback buys nothing.
- **The directory is reached by a pinned name, not DNS.**
  `ldap.holonet.<domain>` is written to `/etc/hosts` with the site's `k8s.ldap` address from `topology.toml`, so resolving identities needs no resolver at boot and no overlay network.
  SSSD is handed the repo's root CA alone, as a content-addressed store file: a path under `inputs.self` would change with every commit and restart SSSD on every deploy.
- **The issuer and client ID are written in three places** that must agree: `opkssh.nix` (what hosts accept), `programs/terminal/opkssh.nix` (what clients request), and the `opkssh` application in `tofu/authentik`.
  The client is public, so its ID is not a secret.

## User-level services

- Linux: systemd user units (`systemctl --user`, `OnCalendar`/`Persistent` timers).
  macOS: launchd agents (`launchd.agents.*`, `ProgramArguments` / `StartCalendarInterval`).
  Cross-platform user services are written twice behind an `isLinux` split.
- If the HM half depends on a system daemon, the aspect must configure (or assert) both halves — enabling only the HM side silently breaks.
- macOS: some services/apps need one-time manual TCC permission grants in System Settings that cannot be automated — note it in the aspect when true.
