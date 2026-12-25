# Design

## Context

See proposal.md for motivation.
What the repo and the live clusters show today:

- **SSSD config.** `modules/services/ldap.nix` runs SSSD with `id_provider`, `auth_provider`, `access_provider`, `chpass_provider`, and `sudo_provider` all `ldap`, `enumerate = true`, `cache_credentials = true`, and `sshAuthorizedKeysIntegration = true`.
  Every non-secret value (URI, base DN `dc=compute`, search bases, access filter, bind DN) sits in the `ldap` sops env file.
  The URI is `ldap://10.144.73.1:389` with StartTLS and `ldap_tls_reqcert = allow`, an address on a ZeroTier network that no longer exists (the current overlay is `10.42.32.0/24` and `10.42.42.0/24`).
- **No LDAP outpost.** `tofu/authentik/apps.tofu` has no `type = "ldap"` entry and discovery only yields HTTPRoute-backed apps, so `active-outposts` in `apps.outposts.tofu` drops both `da-ldap` and `en-ldap`.
  da's `auth` namespace runs only `ak-outpost-proxy`.
  The `authentik/app` module, the `ldap-authn` bind flow, and a `moved` block for `site["da-ldap"]` are all still present.
- **sshd.** `modules/services/openssh.nix` sets `AuthenticationMethods = "publickey"` and `PasswordAuthentication = false`, so PAM `auth` never runs for sshd; only `account` and `session` do.
- **Escalation.** The four hosts take `lab` from the `server` suite, and `lab` includes `<rbn/system/security/doas>`, which forces `security.sudo.enable = false` and aliases `sudo` to `doas`.
  The `security.sudo.package` override and `sudoers = [ "sss" ]` in `ldap.nix` therefore configure a disabled program.
- **authentik.** Core is 2026.5.4 at da only, published as `id.<root>` through a Cloudflare Tunnel.
  The web flow's MFA stage accepts `totp`, `duo`, and `webauthn` with `not_configured_action = "configure"`.
  The `ldap-authn` flow's MFA stage accepts `totp`, `duo`, `webauthn`, and `static` with `not_configured_action = "skip"`, and a policy skips it for app-password binds.
- **authentik's LDAP provider** (docs, 2026.11): binds support Duo, TOTP, and static codes, the code appended as `password;123456`; WebAuthn and SMS are not supported; it serves users and groups only, no sudo rules; `cached` bind mode keeps a successful bind in memory for the session duration.
- **uid numbers.** `secrets/users.sops.yaml` is the single source of `uidNumber`/`gidNumber` (as strings); tofu writes them to authentik user attributes, and the LDAP provider serves a custom attribute in place of its computed value.
- **opkssh.** nixpkgs pins 0.17.0 and ships `services.opkssh` (`providers`, `authorizations`); the module sets `services.openssh.authorizedKeysCommand` and installs a setuid-less wrapper at `/run/wrappers/bin/opkssh`.
  Upstream is 0.20.0, lists authentik as tested, and supports policy plugins under `/etc/opk/policy.d`.
  Its JWKS cache arrived in 0.19.0 and is absent from the pinned 0.17.0 source; 0.20.0 also fixes two security issues, one of them a mis-parse of group claims in policy enforcement (#697).
  Without the cache, each `opkssh verify` downloads authentik's signing keys, and sshd runs it twice per login.
- **Consumers of the identities.** The in-flight `nfs-user-homes` change mounts per-user NAS homes and provisions them on da-gr75 from `getent passwd`; it assumes enumeration and stable uids.

Constraints: usernames and other facts about people stay out of the repo, so no per-user line can be written in Nix; `users.mutableUsers = false`; markdown and Nix style per the root `AGENTS.md`.

## Goals / Non-Goals

**Goals:**

- Every directory session has passed an authentik second factor.
- SSH supports Duo, TOTP, and passkeys through a web sign-in.
- Neither identity resolution nor authentication needs ZeroTier.
- Host access is one piece of host data, enforced twice.
- `lab`, root, deploy-rs, and the build mesh are provably outside the blast radius.

**Non-Goals:**

- Console or graphical login for directory users, deferred to a later change (D7 records what it would take).
- Per-user NFS authentication.
  Exports stay `sec=sys` with their current options; access over NFS is decided by directory uid and gid on the files, and the export's client match is the trust boundary.
  Kerberos would need a KDC, and `root_squash` is the follow-up `nfs-user-homes` already names.
- Samba, deferred to its own change for da-gr75 and en-t65-1.
  How SMB users authenticate is undecided and is that change's first question.
- macOS or Windows login, and any host beyond the four named.
- Declaring directory users in Nix.
- Changing the web authentication flow, the `ldap-authn` bind flow, the authenticator setup flows, or who is in which group.
- Per-command escalation rules.

## Decisions

**D1. Identity from SSSD, authentication per surface.**
SSSD stays as the NSS source because it already gives enumeration, caching, and uids that agree with the NAS, and nothing else in reach does so without a user list in the repo.
What changes is that SSH no longer asks SSSD who someone is.
Alternatives: authentik Agent with `libnss-authentik` (preview, no Nix package, telemetry that cannot be disabled); declaring users in Nix from `users.sops.yaml` (the file is encrypted at evaluation time and holds usernames).

**D2. One LDAP provider, attached to an outpost in every site.**
The provider is a single frozen app, `Compute`, whose slug gives base DN `dc=compute` (unchanged, so existing DNs and the bind DN keep their shape).
`apps.outposts.tofu` selects providers by `app.site`; it gains an optional per-app `sites` list defaulting to `[site]`, and the LDAP app lists both sites.
One provider means one base DN and one uid space, which Requirement "Directory identities resolve consistently" needs; two providers would compute different fallback uids.
Alternative: one outpost at da reached from en over ZeroTier, which is the dependency this change removes.

**D3. Search mode `cached`, bind mode `direct`.**
`cached` search lets the outpost answer SSSD's lookups and five-minute enumeration from memory instead of one core API call per query across the WAN from en.
Bind mode stays `direct`: the only bind is the search account's, and `cached` would add nothing but a remembered credential in the outpost.
`mfa_support = false`, since no person binds and nothing should split a credential at `;`.

**D4. The outpost is a LoadBalancer on a pinned in-site address, named by `/etc/hosts`.**
Each site's directory endpoint takes one address from that site's `lb-pool`, recorded in `topology.toml` as `networks.<site>.k8s.ldap` beside `vip` (`10.32.1.3` and `10.36.1.3`) and read by both tofu and Nix.
It is a full address per site, not one shared offset, because that is how the file already records `vip` and its schema is closed; `topology.schema.json` gains the one optional key.
Hosts reach it by a name the provider's certificate covers, pinned to the in-site address with `networking.hosts`, so resolution needs neither the router's static DNS (whose `match_subdomain` entry shadows exact records) nor any DNS at boot.
Only 636 is exposed.
Checked against authentik `version/2026.5.4` (task 1.5):

- `kubernetes_service_type: LoadBalancer` is the outpost config key for the Service type.
- There is no key for a Service address or annotations.
  The only route is `kubernetes_json_patches`, a map keyed by reconciler name (`service` for the protocol Service, `service-metrics` for the metrics one) to RFC 6902 operations.
- The reconciler re-applies the patch to the live object on every pass and updates whenever that changes anything, so only an idempotent operation settles: `add /spec/loadBalancerIP` does, while adding one annotation key fails when the reference object has no annotations map.
- The LDAP outpost's Service carries `ldap` 389, `ldaps` 636, and `http-metrics` 9300, in that order.
  Removing a port by index is not idempotent, so the controller's own Service cannot be made to expose 636 alone.
- `Outpost.providers` is a plain many-to-many and the serializer checks only the provider type, so one provider on two outposts is allowed (D2 stands).

"Only 636 is exposed" therefore cannot be met by the outpost's own Service, so the endpoint is a second Service that this repo's kubernetes tree owns (decided 2026-12-24).
`kubernetes/apps/auth/ldap` holds one LoadBalancer Service, `ldap`, with the single port 636 and `lbipam.cilium.io/ips: "${LB_PREFIX}.3"`, selecting the outpost's pods by the labels the controller stamps on them (`app.kubernetes.io/managed-by: goauthentik.io`, `goauthentik.io/outpost-type: ldap`) and targeting the container port named `ldaps`.
Both sites list it: da through `apps/auth`, en through `apps/auth/remote-cluster`.
The outpost keeps its own Service as the default ClusterIP, so tofu sets no Service key and no JSON patch, and the plaintext port stays inside the cluster.
The octet `.3` is written in the manifest and the full addresses in `topology.toml`; nothing derives one from the other, so the manifest carries a comment naming the key it tracks.
Alternatives: the outpost's Service patched with `loadBalancerIP` (exposes 389 and the metrics port on the lab network); a NodePort (da-vcx-2 is not a cluster node, and node addresses have moved before); a ClusterIP (unreachable from da-vcx-2); a DNS record on the relay (the shadowing problem above).

**D5. LDAPS with `ldap_tls_reqcert = demand`.**
The provider gets `certificate` and `tls_server_name`; hosts get `ldaps://<name>:636`, `ldap_tls_cacert` pointing at the issuing CA's public certificate from `secrets/certificates/`, and no StartTLS.
One provider carries one certificate, so the name is site-neutral and both sites trust the same anchor.
The directory server name is `ldap.holonet.jm0.io` and the trust anchor is `secrets/certificates/root.crt` ("Rebellion Root CA", valid to 2046-05-19), handed to SSSD alone instead of the system bundle so that only this root can vouch for the directory (task 1.3).
The name sits under `*.holonet.jm0.io`, which the root already signs for the relays (`secrets/certificates/wildcard.crt` verifies against `root.crt`), and it is site-neutral.
authentik presents a dedicated leaf for that one name, issued from the root key in 1Password (decided 2026-12-24), so the relays' wildcard key is never loaded into authentik and a leak of either key does not expose the other service.
The pair lives in `secrets/authentik.sops.yaml` as `certs.ldap.crt` and `certs.ldap.key`, beside the client secrets tofu already reads there, and tofu uploads it as its own `authentik_certificate_key_pair`.
A public copy is tracked as `secrets/certificates/ldap.crt`, the way `wildcard.crt` is, so its name and dates can be read without decrypting anything.
`just bootstrap mint-leaf ldap.holonet.jm0.io` issues it: secretspec hands the root key to `openssl` as a temporary file (`ROOT_CA_KEY`, scope `pki`, in `bootstrap/secretspec.toml`), so the key never lands in the repo or the shell's environment.
The leaf is valid 825 days, like the relays' certificate, and has to be re-issued with the same recipe and re-applied before it lapses: SSSD stops resolving new identities the moment it does.
The certificate authentik already holds (`certs.lab.crt`) could not be read from here and is not used.

**D6. SSSD authenticates no one: `auth_provider = none`.**
With sshd publickey-only and escalation passwordless (D11), nothing on a host needs to check a directory password, so SSSD is not given the means to.
A password typed for a directory user at any prompt therefore fails locally and never reaches the directory, which is the spec's "No host accepts a password for a directory user".
`access_provider = ldap` stays, because PAM `account` is what enforces D10.
`chpass_provider = none`, `sudo_provider = none`, and `services = nss, pam`; the `ssh` and `sudo` responders, the `sudoers` NSS database, the sudo package override, and `sshAuthorizedKeysIntegration` are removed.
`cache_credentials` is dropped with the provider.
`enumerate = true` stays for the NAS provisioner.

**D7. Console login is deferred, and the bind flow is left alone.**
`tofu/authentik/flow.ldap.tofu` is not edited: the search account binds through it with an app password, which its existing policy exempts from the MFA stage.
A later change that wants console login has two routes, neither taken here.
An LDAP bind (`auth_provider = ldap`) supports a TOTP or recovery code appended as `password;code`, or a Duo push, never a passkey; it would also need the flow's MFA stage to deny unenrolled users instead of skipping them, and `cache_credentials = false`.
The authentik Agent's PAM module supports passkeys but is an early preview, Enterprise-licensed for local login, and unpackaged for Nix.

**D8. A dedicated public OAuth client for opkssh, with `sub` set to the username.**
A frozen `opkssh` app: `type = "oauth"`, `client_type = "public"`, `sub_mode = "user_username"`, the three `http://localhost:{3000,10001,11110}/login-callback` redirect URIs, the existing `groups` scope, and the web `authn` flow.
The client ID is a fixed readable string, since a public client's ID is published in every user's client config and the Nix side must name it in plaintext.
The issuer is `https://id.<root>/application/o/opkssh-oauth/` because the app module slugs applications `<slug>-<type>`.
The client is not reused by any other service, as opkssh's docs require.
The key lifetime is opkssh's `24h`.

**D9. Authorization by a policy plugin, not per-user `auth_id` lines.**
opkssh's `auth_id` maps a principal to an identity or group, so `oidc:groups:compute` on a per-user account would let any member sign in as any other; a correct file needs one line per user, which needs usernames in the repo.
A plugin under `/etc/opk/policy.d` prints `allow` only when all hold:

- the token's issuer and audience are this deployment's;
- the requested principal equals the token's `sub`;
- the principal is not a declared local account and its uid is at least 1000;
- the token's groups intersect the host's `login.groups`.

`auth_id` stays empty and `services.opkssh.providers` names authentik alone, replacing the module's Google, Microsoft, and GitHub defaults.
Read from the 0.20.0 source (task 1.4): the plugin directory, config, and command are each checked for owner `root` and an exact mode (`0700`/`0750`/`0755`, `0640`, and `0555`/`0755`), with no group check, so a store-path command passes and only the config needs a real file with mode `0640`.
`OPKSSH_PLUGIN_GROUPS` is a JSON array, or the empty string when the claim is absent.
Those owner checks, and the one on `/etc/opk/config.yml`, shell out to `stat`, and sshd starts `AuthorizedKeysCommand` with a fixed `PATH` (`/usr/bin:/bin:/usr/sbin:/sbin` plus its own `bin`) that holds no `stat` on NixOS.
Unwrapped, opkssh would ignore the config, and with it the cache, and refuse every plugin, so the aspect wraps the package to prepend coreutils; the nixpkgs module's own `auth_id` path is unaffected because it checks mode only.
The module also creates no `/var/log/opkssh.log`, the only place a refusal is explained, so the aspect creates it `root:opksshuser 0660` as upstream's installer does.
"A declared local account" is every name in `users.users`, not only the `isNormalUser` ones: build and service accounts with a uid of 1000 or more exist, and no directory user should be able to assume one.
`opkssh verify` also reads a per-user `~/.opk/auth_id` through `sudo -n opkssh readhome`; that file would let a user hand their account to another identity, and it stays inert only while the verify account has no rule allowing that command, which the aspect must never add.
Alternative kept in reserve: a timer that renders `auth_id` from `getent group`, used only if the plugin cannot be made to work on NixOS.

**D10. Host access is host data, enforced at two layers.**
`den.schema.host.options.login.groups` (default `[ "compute" ]`) and `login.escalation-groups` (default `[ "compute-manager" ]`), colocated with the aspect that reads them.
The opkssh plugin checks `login.groups` against the token.
SSSD's `ldap_access_filter` is generated from the same list as `(&(ak-active=true)(|(memberOf=cn=<g>,ou=groups,dc=compute)…))`, and `sssdStrictAccess` makes PAM `account` enforce it for sshd.
The second layer is what refuses a removed or deactivated user whose 24-hour key has not expired.

**D11. Escalation rules for both doas and sudo.**
The aspect emits a `noPass` rule for `login.escalation-groups` under `security.doas.extraRules` and the equivalent `NOPASSWD` rule under `security.sudo.extraRules`.
The four hosts run doas today; writing both keeps the behavior if a host switches, and a rule for a disabled program is inert.
Groups resolve through NSS at the time of the command.

**D12. Aspect layout.**
`<rbn/services/ldap>` keeps the identity half: SSSD, the PAM `account` and `session` wiring, the access filter, the escalation rules, and the host schema.
Its existing `security.pam.services.{sshd,login}` blocks are left as they are, since `nfs-user-homes` attaches its login gate to both.
A new `<rbn/services/opkssh>` holds the SSH half and includes `<rbn/services/ldap>`, since an SSH sign-in is useless without an identity.
The client side is a program aspect included by the user on da-n1x.

**D13. A search account in tofu.**
A service account, `ldap-compute`, with an app-password token and an RBAC role granting `search_full_directory` on the provider; hosts bind as `cn=ldap-compute,ou=users,dc=compute`.
Without that permission a bind sees only its own entry and enumeration returns one user.
It is the only identity bound to the LDAP application, so it is the only one that can bind at all: listing a user needs no access to the application, and with `auth_provider = none` no person ever binds, so granting the `compute` groups access would only open a password check that nothing uses.
The token's key is generated by authentik and tofu does not read it back, which keeps it out of state; an operator copies it once from authentik into the hosts' `ldap` sops secret as `LDAP_DEFAULT_AUTHTOK`.

**D14. opkssh's JWKS cache is on: fresh for 1 hour, fallback for 24.**
`/etc/opk/config.yml` sets `cache.base_dir`, `max_age: 1h`, and `fallback_max_age: 24h`; the NixOS module does not manage that file, so the aspect writes it, creates the cache directory owned by the verify account with mode `0700`, and runs `opkssh cache clean` daily.
A copy younger than `max_age` is used with no network request; an older one is refreshed, and only when that download fails is a copy up to `fallback_max_age` old accepted.
The fallback equals the key lifetime on purpose: past 24 hours every sign-in key has expired and a new one needs authentik anyway, so a longer fallback buys nothing.
This matters because authentik runs on da-vcx-1 alone; without the cache a reboot of that node locks directory users out of the other three hosts while their keys are still valid.
It needs opkssh 0.19.0 or later, so the aspect uses 0.20.0, overriding the nixpkgs package until nixpkgs carries it.
The cache changes availability only: signature, expiry, the D9 checks, and the D10 PAM layer all still apply.
Alternatives: upstream's default fallback of twice `max_age` (covers a restart, not an evening's outage); no cache (two tunnel round-trips per login and no outage tolerance).

**D15. The login hosts read no key from a home directory.**
The hosts' OpenSSH (10.6p2, `user_key_allowed` in `auth2-pubkey.c`) tries the authorized-keys files first and runs `AuthorizedKeysCommand` only when no file matches.
With `~/.ssh/authorized_keys` in that list, a directory user who signed in once could leave a static key behind and from then on skip authentik, its second factor, and the token's group check, with only the PAM `account` filter still applying.
The opkssh aspect therefore sets `services.openssh.authorizedKeysInHomedir = false` (decided 2026-12-24), which leaves `/etc/ssh/authorized_keys.d/%u`, a directory only Nix writes.
Nothing declared loses access: `lab` and root take their keys from there already.
It applies to every account on a login host, local ones included, so a key someone added by hand to `lab`'s home stops working on deploy.

## Risks / Trade-offs

- [The plugin is the only thing stopping one user signing in as another] → the checks in D9 are a short shell script with its own test matrix (task group 4), and D10's PAM layer still requires the _requested_ account to be in an allowed group.
- [nixpkgs pins opkssh 0.17.0 and this design needs 0.20.0] → task 1.4 overrides the package first, and the first task groups prove the whole SSH path on one host before any other host changes.
- [`AuthorizedKeysCommand` is now part of every host's sshd] → the hosts' OpenSSH (10.6p2, `user_key_allowed` in `auth2-pubkey.c`) tries the authorized-keys files first and runs the command only when no file matches, so `lab`'s static key is accepted without `opkssh verify` ever starting; the spec's break-glass scenario still tests it with authentik blocked.
- [The same ordering would accept a key in a directory user's own `~/.ssh/authorized_keys` before opkssh is consulted, with no second factor] → D15 stops the hosts reading that file.
- [The directory certificate expires 825 days after it is issued, and nothing warns before it does] → identities already cached keep resolving and `lab` is unaffected, but new lookups fail until it is re-issued; the expiry date is readable from the tracked public certificate.
- [SSH sign-in needs authentik reachable through the tunnel] → `lab` is unaffected, and D14 lets keys that are still valid keep working for up to 24 hours.
- [A signing key removed from authentik stays trusted on a host until its cached copy passes `max_age`, or `fallback_max_age` if an attacker can also cut the host off from authentik] → the window is bounded at 24 hours, the signing key leaving authentik's control already means every OIDC client is compromised, and removing the cache directory on a host ends the window at once.
- [The cache only exists on a host where someone signed in within the fallback window] → a rarely used host gets no outage tolerance; opkssh documents no way to pre-warm it, and `lab` remains the path in.
- [Anyone who can run code as the verify account can plant a JWKS and forge tokens] → that account runs nothing but `opkssh verify`, and the cache directory is `0700` under root-owned parents.
- [A node that hosts the outpost looks itself up through it] → no unit orders on SSSD, `lab` is local, and identity caching covers the outpost pod restarting.
- [en's outpost is deployed by da's authentik over ZeroTier] → that is deploy-time only; at runtime the outpost dials `id.<root>` over HTTPS.
- [Removing `sshPublicKey` login locks out anyone relying on it] → the migration announces it and keeps the old path until opkssh is proven per host.
- [Passwordless escalation makes a stolen 24-hour key a root credential] → the key is bound to a web MFA login, expires in a day, and the manager group is small; shortening the lifetime is one option value.
- [A recreated provider could renumber users lacking an explicit `uidNumber`] → task group 1 checks every directory user against NAS ownership before anything is applied.

## Migration Plan

1. Tofu and the directory Service first, with no host change: LDAP app, outposts, search account, opkssh app.
   The Service reaches the clusters through Flux, so its commit has to be on the pushed line before the endpoint exists; it is harmless ahead of the outpost, with no endpoints behind it.
   Verify with `ldapsearch` from a host and `opkssh login` from da-n1x.
   Nothing on the hosts reads these yet.
2. da-vcx-1: deploy both aspects, run the full scenario set, keep a `lab` session open throughout.
3. da-gr75, da-vcx-2, en-t65-1, one at a time, same checks.
4. Trim the `ldap` sops secret to the credential once all four hosts read the Nix values.
5. Only then apply `nfs-user-homes`: its inventory, migration, and login tests all need directory users who resolve and can sign in, which this change is what provides.
   Until it lands, directory users are kept off da-vcx-1 and da-vcx-2, where a login would create a local home that change later has to move aside.

Rollback at any step is the previous NixOS generation (deploy-rs magic rollback applies) and, for tofu, removing the two apps; `lab` access is never in the path being changed.

## Open Questions

- Should the key lifetime be shorter than 24 hours on da-gr75, which holds the storage?
  If it is, that host's `fallback_max_age` shortens with it.
