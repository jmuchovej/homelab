# Proposal

## Why

Directory users are meant to sign in to the NixOS hosts with their authentik accounts, and today nothing behind that works: `modules/services/ldap.nix` points SSSD at `ldap://10.144.73.1:389`, an address on a retired ZeroTier network, while tofu defines no LDAP application, so authentik deploys no LDAP outpost at either site.
The design it encodes also cannot deliver what is wanted even when it runs: sshd accepts only public keys, so a directory user's SSH login is a static key read from LDAP with no second factor, and an LDAP bind can never carry a passkey or a web sign-in.
This change rebuilds host login so that every directory session passes authentik's MFA, with no dependence on the cross-site overlay.

## What Changes

- **Identity and authentication are split.**
  SSSD keeps supplying identities (uid, gid, home, shell, group membership) from authentik's LDAP provider, and stops being the way anyone proves who they are over SSH.
- **An LDAP application returns to tofu**, served by an outpost in each site's cluster and reached by hosts at an in-site address over LDAPS with certificate validation.
  **BREAKING**: the plaintext `ldap://` endpoint with StartTLS and `ldap_tls_reqcert = allow` is gone; a host that cannot validate the server certificate gets no directory.
- **SSH sign-in moves to opkssh.**
  A user runs `opkssh login`, completes authentik's normal web authentication flow (Duo, TOTP, or a passkey), and receives an SSH key valid for 24 hours that the host verifies against authentik's signing keys.
  **BREAKING**: `sshPublicKey` attributes in the directory are no longer honored; SSSD's authorized-keys integration is removed because sshd accepts a single `AuthorizedKeysCommand`.
- **The login hosts stop reading `~/.ssh/authorized_keys`.**
  sshd consults key files before opkssh, so a key left in a home directory would bypass the web flow.
  **BREAKING**: on the four hosts only keys declared in Nix are accepted as static keys, for every account.
- **Valid sign-in keys outlast a short authentik outage.**
  Hosts cache authentik's signing keys, using a copy for an hour without refetching and falling back to one up to 24 hours old only when authentik cannot be reached.
- **A person signs in only as themself.**
  The host admits an opkssh key only when the requested account equals the token's username and the token carries one of the host's allowed groups; a directory credential can never open a declared local account such as `lab`.
- **Directory accounts get no console login in this pass.**
  SSSD authenticates no one, so no host accepts a password for a directory user on any surface; SSH through the web flow is the only way in.
  Console login is deferred to a later change.
- **Escalation is passwordless for a manager group.**
  Members of the host's escalation groups (default `compute-manager`) run commands as root without a password, on the grounds that every directory session already passed MFA.
  The dead sudo-over-LDAP wiring (`sudo_provider = ldap`, the `sudoers` NSS database, the SSSD-enabled sudo build) is removed; authentik's LDAP serves no sudo rules.
- **Host access is a per-host group list**, read by both the SSH policy and SSSD's access filter, replacing the filter string kept in sops.
- **Non-secret directory settings leave sops.**
  The base DN, search bases, URI, and bind DN become Nix values; only the search account's credential stays secret.
- **NFS access rides on the same identities.**
  Exports stay `sec=sys`, so what a directory user may read or write over NFS is decided by their directory uid and groups on the files, identical on the NAS and on every client; nothing about NFS authenticates a person.
- **Scope**: da-vcx-1, da-vcx-2, da-gr75, and en-t65-1 accept directory logins.
  da-n1x is a client only and gains the opkssh client configuration.

## Capabilities

### New Capabilities

- `host-login`: how people with authentik accounts sign in to NixOS hosts, covering where identities come from, how SSH and escalation authenticate and authorize, and what keeps working when the directory or authentik is unreachable.

### Modified Capabilities

- None.
  `nas-attachment` (introduced by the in-flight `nfs-user-homes` change, not yet a main spec) relies on directory users enumerating with stable uids; this change preserves that and alters none of its requirements.

## Impact

- **Nix modules**: `modules/services/ldap.nix` (rewritten: LDAPS, identity only, access filter from host data, escalation rule, no sudo or ssh responders), a new `modules/services/opkssh.nix` (server side, policy plugin, host schema for allowed groups), the four host files (host data), and an opkssh client aspect for da-n1x.
  `modules/services/openssh.nix` keeps `AuthenticationMethods = "publickey"`; opkssh keys arrive as public keys.
- **Tofu**: `tofu/authentik/apps.tofu` (an LDAP app and an `opkssh` OAuth app), `tofu/authentik/app/` (LDAP provider TLS and search settings), `tofu/authentik/apps.outposts.tofu` (one provider served at several sites), a certificate key pair for the directory, and a search service account with its role.
- **Kubernetes**: a new `kubernetes/apps/auth/ldap` at both sites, a LoadBalancer Service exposing only LDAPS on the directory endpoint's address.
- **Topology**: `topology.toml` gains the per-site endpoint address, and `topology.schema.json` the key for it.
- **Secrets**: `secrets/secrets.sops.yaml` `ldap` shrinks to the search account's credential; `secrets/authentik.sops.yaml` gains the `opkssh` client keys and the directory certificate pair, whose public half is also tracked under `secrets/certificates/`.
- **Dependencies**: `opkssh` 0.20.0 and the nixpkgs NixOS module for it.
  nixpkgs pins 0.17.0, which has no signing-key cache and lacks two security fixes, so the package is overridden until nixpkgs catches up.
- **Live hosts**: `lab` and `root` logins, deploy-rs, and the Nix build mesh use static keys and local accounts and are not routed through any of this.
  Directory users must run `opkssh login` on their own machine before SSH works.
- **`nfs-user-homes`**: unchanged in requirements; its login gate and NAS-side provisioner keep reading the same SSSD identities, and both changes edit `modules/services/ldap.nix` documentation.
- **Not touched**: the web authentication flow and its authenticators, the `ldap-authn` bind flow, the proxy outposts, Tailscale and ZeroTier membership, macOS login, the NFS export options (`sec=sys`, `no_root_squash`, the lab CIDR as client match), and any host outside the four listed.
- **Deferred to its own change**: Samba, to be served from da-gr75 and en-t65-1.
  `modules/services/samba.nix` stays as it is and stays unincluded.
