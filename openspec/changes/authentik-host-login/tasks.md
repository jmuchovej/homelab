# Tasks

## 1. Baseline and unknowns that gate the build

- [x] 1.1 Record the evaluation baseline: `nix eval .#nixosConfigurations.<host>.config.system.build.toplevel.drvPath` for da-vcx-1, da-vcx-2, da-gr75, and en-t65-1, plus `nix build .#checks.x86_64-linux.den-tests`; note which succeed so group 7 compares like for like
  - Baseline at `main` `ee5bc734` (2026-12-23): all four hosts evaluate, `den-tests` passes 7/7.
    The derivation paths move with every commit, so group 7 re-evaluates at its own base instead of comparing against paths recorded here.
- [x] 1.2 Confirm every directory user carries an explicit string `uidNumber` and `gidNumber` in `secrets/users.sops.yaml`, and compare each against the numeric owner of that user's directory under `/impulse/home` on da-gr75 (`ls -ln`); verify by a written list with zero mismatches, or stop and resolve each mismatch before group 2
  - On the operator's word (2026-12-24), not read from here: `/impulse/home` on da-gr75 holds no user directories, so there is nothing to mismatch, and the directory's `uidNumber` and `gidNumber` values start at 10000.
    Task 2.6 checks the served values against that floor.
- [x] 1.3 Read the SANs of `secrets/certificates/wildcard.crt` and its issuer (`openssl x509 -noout -ext subjectAltName -issuer`), pick the site-neutral directory server name it covers or decide to issue a dedicated leaf from the repo CA, and record the name and trust-anchor file in design.md D5; verify the chosen name validates against the chosen CA with `openssl verify`
  - The name (`ldap.holonet.jm0.io`), the trust anchor (`secrets/certificates/root.crt`), and the choice of a dedicated leaf are recorded in D5.
    The leaf was issued with `just bootstrap mint-leaf ldap.holonet.jm0.io` on 2026-12-24 and expires 2029-03-29; `openssl verify -CAfile secrets/certificates/root.crt secrets/certificates/ldap.crt` passes, and the plan creates the certificate pair from `certs.ldap.crt` and `certs.ldap.key`.
- [x] 1.4 Provide `opkssh` 0.20.0, by a repo overlay under `_overlays/` unless the pinned nixpkgs already carries it (it pins 0.17.0, which has no JWKS cache and lacks the #696 and #697 fixes); verify the package builds, `opkssh --version` reports 0.20.0, and `opkssh cache check --help` and the policy-plugin docs in its source both exist
- [x] 1.5 Against authentik's outpost docs for 2026.5, confirm the config keys that make an outpost Service a LoadBalancer with a pinned address, and confirm one provider may be attached to two outposts; verify by noting the exact keys in design.md D4, or stop and revise D2/D4 if either is unsupported

## 2. Tofu and Kubernetes: LDAP provider, outposts, endpoint, search account

- [ ] 2.1 Add the directory endpoint's address to `topology.toml` as `networks.<site>.k8s.ldap` beside `vip` (`10.32.1.3`, `10.36.1.3`) and allow the key in `topology.schema.json`; verify `nix eval` reads both addresses, `tombi lint topology.toml` passes, and no existing Service uses either address (`kubectl get svc -A` at both sites)
  - Done so far: both files edited, `tombi lint` passes, `nix eval` of `networking.hosts` gives `10.32.1.3` on da-vcx-1 and `10.36.1.3` on en-t65-1, and da has no Service on `10.32.1.3`.
    Tofu no longer reads the address: the Service that takes it lives in the kubernetes tree (2.8).
    Still open: the en Service list, since en's API has been unreachable from da-n1x on both attempts.
- [x] 2.2 Extend `tofu/authentik/app/` so the LDAP provider takes `certificate`, `tls_server_name`, and `search_mode = "cached"` with `bind_mode = "direct"` and `mfa_support = false` (no person binds, so nothing should split a credential at `;`), drop the commented-out `search_group`, and upload the directory leaf from `secrets/authentik.sops.yaml` as its own certificate key pair; verify `just tofu::plan` on an unchanged app set shows no diff for proxy or OAuth providers
  - Planned on 2026-12-24 with en marked offline (`just tofu::ak-offline en`, see `tofu/AGENTS.md`) and no `-exclude`: 14 to add, 0 to change, 0 to destroy.
    That one plan is the evidence for 2.2 to 2.5, 3.1, and 3.2; en's four apps came from the routes last read into state, so a route added at en since then is not in it.
- [x] 2.3 Add the frozen `compute` LDAP app to `tofu/authentik/apps.tofu` with an optional `sites` list naming da and en, and with no group granted access, since the search account from 2.5 is the only identity that binds; verify the plan creates one `authentik_provider_ldap` with `base_dn = "dc=compute"` and one application
  - The plan creates `tf-compute-ldap` with `base_dn = "dc=compute"` and the `Compute` application, with no access binding.
- [x] 2.4 Teach `tofu/authentik/apps.outposts.tofu` to attach an app's provider to every site in its `sites` (default `[site]`), leaving the outpost's own Service as authentik writes it; verify the plan creates exactly `site["da-ldap"]` and `site["en-ldap"]` and leaves both proxy outposts untouched
  - The plan creates `site["da-ldap"]` and `site["en-ldap"]` and touches neither proxy outpost.
- [x] 2.5 Declare the search service account `ldap-compute`, its app-password token, an RBAC role granting `search_full_directory` on the provider, and its binding to the application; verify the plan shows the account, token, role, permission, and binding and no change to any human user
  - Written in `tofu/authentik/directory.ldap-search.tofu`; the plan creates the account, its token, the role, the permission, and the binding, and changes no existing user.
    The plan could not catch that the permission was written as a bare codename: the first apply failed on it with a 405, and it is now `authentik_providers_ldap.search_full_directory`, which only a successful apply in 2.6 confirms.
- [ ] 2.6 Apply, copy the search account's token key from authentik into the hosts' `ldap` sops secret as `LDAP_DEFAULT_AUTHTOK`, then verify at each site that `kubectl -n auth get svc ldap` is a LoadBalancer on the pinned address with only 636, that nothing answers on that address's port 389, that `ldapsearch -H ldaps://ldap.holonet.jm0.io:636 -b dc=compute` as the search account returns every directory user with a `uidNumber` of 10000 or more, that the same search fails when pointed at the wrong CA, and that `tofu/authentik/flow.ldap.tofu` shows no diff
- [x] 2.7 Record in `tofu/AGENTS.md` that a provider may be served at several sites and what `sites` does to outpost grouping; verify the new text is one sentence per line and restates nothing already there
- [x] 2.8 Add `kubernetes/apps/auth/ldap`, a LoadBalancer Service exposing only 636 at `${LB_PREFIX}.3` that selects the LDAP outpost's pods, and list it at da and en; verify `kubectl kustomize` of both cluster trees renders the `ldap` Flux Kustomization in `auth` with that site's `LB_PREFIX`, and that the repo's schema hook passes on the new files
  - The port name (`ldaps`) and the pod labels were read from authentik `version/2026.5.4`, and the labels match what da's proxy outpost pods carry today.
    The checkout's installed hook predates `LB_PREFIX`, so the hook was built from the current tree and run by hand.

## 3. Tofu: opkssh OAuth application

- [x] 3.1 Add `opkssh.client-id` (a fixed readable value) and `opkssh.client-secret` to `secrets/authentik.sops.yaml`; verify `just tofu::plan` no longer errors on a missing key once 3.2 is in place
  - Both keys are in the file and the plan reads them without error.
    The plan hides the client ID as sensitive, so that it is literally `opkssh`, the value the hosts and the client are built with, is confirmed only by `opkssh login` in 3.3.
- [x] 3.2 Add the frozen `opkssh` app (`type = "oauth"`, `client_type = "public"`, `sub_mode = "user_username"`, the three localhost `login-callback` redirect URIs) and pass `sub_mode` through the `authentik-app` module call; verify the plan creates one OAuth provider with those values and that every existing OAuth provider keeps `sub_mode = "hashed_user_id"`
  - The plan creates `tf-opkssh-oauth` as a public client with `sub_mode = "user_username"` and the three `login-callback` URIs, under the slug `opkssh-oauth` that the hosts' issuer URL names, and changes no existing OAuth provider.
- [ ] 3.3 Apply, run `opkssh login` on da-n1x against the issuer and client ID with scopes `openid profile email groups`, and decode the resulting ID token; verify the browser runs the normal web flow with MFA, and that `sub` is the username, `aud` is the client ID, and `groups` lists group names

## 4. Nix: SSH sign-in aspect (`modules/services/opkssh.nix`)

- [x] 4.1 Add `den.schema.host.options.login.groups` (default `[ "compute" ]`) and `login.escalation-groups` (default `[ "compute-manager" ]`) in `modules/services/ldap.nix`; verify `nix eval` of a host's `login.groups` returns the default before any host sets it
- [x] 4.2 Create `rbn.services._.opkssh` including `<rbn/services/ldap>`: enable `services.opkssh` with the package from 1.4, `providers` naming authentik alone with lifetime `24h`, and no `authorizations`; verify the built system's `/etc/opk/providers` has exactly one line and `/etc/opk/auth_id` is empty
- [x] 4.3 Write the policy plugin with `pkgs.writeShellApplication` implementing design.md D9, baking in the issuer, client ID, `login.groups`, and every account the host declares in `users.users`; verify by running it by hand over a matrix of environment values: own account in an allowed group (allow), another user's account (deny), `lab` (deny), a uid below 1000 (deny), no allowed group (deny), wrong issuer (deny), wrong audience (deny)
  - Ran as a derivation in the Linux build sandbox, 21 cases (3 allow, 18 deny), all as expected.
- [ ] 4.4 Install the plugin and its `/etc/opk/policy.d/*.yml` with the owner, group, and mode opkssh requires; verify on a built system that `opkssh verify` loads the plugin without a permissions error, and if a store-path command cannot satisfy the check, stop and revisit design.md D9 instead of loosening the check
  - Done so far: the config renders `root:opksshuser 0640`, the command is a root-owned `0555` store path, and the package is wrapped so `stat` resolves under sshd (design.md D9).
    Still open: the on-host check, which needs a deployed host and a real sign-in, so it runs with 7.1 by reading `/var/log/opkssh.log`.
- [x] 4.5 Add a `denTest` beside the aspect (`flake.tests.services.opkssh`): a synthetic host with the aspect and `login.groups = [ "a" "b" ]` renders one provider, an `AuthorizedKeysCommand`, and a plugin naming both groups and excluding its declared users; a host without the aspect renders none of it; verify `nix build .#checks.x86_64-linux.den-tests` passes
- [x] 4.6 Confirm `modules/services/openssh.nix` needs no change: verify the built `sshd_config` still has `AuthenticationMethods publickey` and `PasswordAuthentication no`, and exactly one `AuthorizedKeysCommand`
- [ ] 4.7 Enable the JWKS cache per design.md D14: write `/etc/opk/config.yml` with `cache.base_dir`, `max_age: 1h`, and `fallback_max_age: 24h` at the owner and mode opkssh requires, create the cache directory owned by the verify account with mode `0700`, and add a daily timer running `opkssh cache clean`; verify with the `denTest` from 4.5 that the file renders those three values, and on a built system that `opkssh cache check` run as the verify account passes
  - Done so far: config, cache directory, log file, and daily timer render as specified, and the test asserts the three values.
    Still open: `opkssh cache check` as `opksshuser` on a deployed host, which runs with 7.1.
- [x] 4.8 Stop the login hosts reading keys from home directories per design.md D15 (`services.openssh.authorizedKeysInHomedir = false` in the opkssh aspect); verify the `denTest` from 4.5 asserts it, that all four hosts evaluate with `/etc/ssh/authorized_keys.d/%u` as the only key file, and that `lab` and root still carry declared keys
  - `den-tests` passes 9/9, all four hosts evaluate with that single key file, and da-vcx-1 declares two keys for `lab` and one for root.

## 5. Nix: identity and escalation (`modules/services/ldap.nix`)

- [x] 5.1 Rewrite the SSSD domain per design.md D5 and D6 with URI, base DN, search bases, and bind DN as Nix values and only the bind credential from sops; verify the rendered `sssd.conf` in the built system contains `ldaps://`, `ldap_tls_reqcert = demand`, `auth_provider = none`, `access_provider = ldap`, `sudo_provider = none`, `services = nss, pam`, no `cache_credentials` line, and no credential
- [x] 5.2 Generate `ldap_access_filter` from `login.groups` with `ak-active=true`; verify with a test in `flake.tests.services.ldap` that `[ "a" "b" ]` renders `(&(ak-active=true)(|(memberOf=cn=a,ou=groups,dc=compute)(memberOf=cn=b,ou=groups,dc=compute)))`
  - The test calls the filter function directly instead of building a synthetic host, because the aspect needs sops, which the isolated test hosts do not carry.
- [x] 5.3 Pin the directory server name to the in-site address with `networking.hosts` (address read from `topology.toml` by the host's datacenter) and install the trust anchor from 1.3; verify the da-vcx-1 and en-t65-1 configs each map the name to their own site's address
- [x] 5.4 Remove `sshAuthorizedKeysIntegration`, the `sudoers` NSS database, the `security.sudo.package` override, and the `sudo`/`ssh` responders; verify the four hosts still evaluate and the built `nsswitch.conf` no longer names `sss` for `sudoers`
  - NixOS always writes a `sudoers:` line; it now reads `sudoers: files`.
- [x] 5.5 Emit the escalation rule for `login.escalation-groups` under both `security.doas.extraRules` and `security.sudo.extraRules`; verify the built `/etc/doas.conf` on da-vcx-1 contains a `permit nopass` line for `:compute-manager` and still contains `lab`'s rule
- [x] 5.6 Leave the `security.pam.services.{sshd,login}` blocks as they are; verify the generated `/etc/pam.d/sshd` has the strict `pam_sss` line in `account`, and that the diff of both generated PAM files against the baseline from 1.1 shows no reordering in `session`
- [x] 5.7 Add `<rbn/services/opkssh>` to the four host files and set `login.*` only where a host differs from the defaults; verify all four build and compare against the baseline from 1.1
  - All four host files include it, none overrides `login.*`, and all four system closures build, as the baseline's four evaluated.
- [x] 5.8 Sweep comments in both aspects per the root `AGENTS.md` and lift the rationale into `modules/services/AGENTS.md` (SSH is the only surface for directory users, why SSSD authenticates no one, the two enforcement layers, why the JWKS fallback equals the key lifetime); verify the rule text is one sentence per line and each lifted comment is gone from the Nix

## 6. Client configuration

- [ ] 6.1 Add an opkssh client program aspect (package plus `~/.opk/config.yml` with an `authentik` alias: issuer, client ID, scopes including `groups`) and include it from the user on da-n1x; verify `opkssh login authentik` opens the browser and writes a key without overwriting an existing `~/.ssh` identity
  - Done so far: `modules/programs/terminal/opkssh.nix` is included from john's `provides.da-n1x`, and the da-n1x config renders the file and installs 0.20.0.
    Still open: the login itself, which needs the application from group 3.
- [ ] 6.2 Write the two-line sign-in instruction for unmanaged client machines (install, `opkssh login --provider=…`) where the directory users will find it; verify by following it verbatim on a machine with no opkssh config

## 7. Rollout and system verification

- [ ] 7.1 On da-vcx-1, first confirm no account's only way in is a key in its home directory (`~lab/.ssh/authorized_keys`, `/root/.ssh/authorized_keys`), then deploy with a `lab` session held open; verify the spec's positive scenarios: `getent passwd` enumerates directory users, an allowed user signs in with a passkey and opens `ssh`, and a `compute-manager` member runs `sudo true` without a prompt
- [ ] 7.2 On da-vcx-1 verify the spec's refusals: `ssh <other-user>@host`, a token asserting `lab`, a user in no allowed group, a deactivated user, an `sshPublicKey`-only login, a key the user appended to their own `~/.ssh/authorized_keys`, a console login with a directory user's correct authentik password, and `sudo true` for a non-manager
- [ ] 7.3 On da-vcx-1 block the host's route to `id.<root>` and to the directory endpoint; verify `lab` signs in with its static key in normal time, a deploy-rs activation completes, a directory user holding a valid sign-in key is still admitted from the JWKS cache, a user with no valid key is refused with no password prompt, and cached identities still resolve in `ls -l`; then empty the cache directory and verify the user with the valid key is now refused too; then remove the block
- [ ] 7.4 With authentik reachable on da-vcx-1, sign in over SSH twice within an hour while watching the host's outbound connections; verify the first login fetches the signing keys, the second makes no request to `id.<root>`, and a file appears under the cache directory
- [ ] 7.5 Deploy da-gr75, da-vcx-2, and en-t65-1 one at a time, repeating the home-directory key check and the positive checks from 7.1 on each; verify the same directory user has the same uid and the same `id` group list on all four hosts, and that a file that user creates through an NFS mount on da-vcx-1 shows the same owner and group, by name and number, on da-gr75
- [ ] 7.6 On en-t65-1 stop ZeroTier and connect over the lab address with a valid sign-in key; verify the session opens and the identity resolves, then restart ZeroTier
- [ ] 7.7 Trim the `ldap` entry in `secrets/secrets.sops.yaml` to the bind credential; verify all four hosts rebuild and SSSD starts with the trimmed secret
- [ ] 7.8 Run `openspec validate authentik-host-login --strict`; verify it passes

## Workflow follow-up

- Archive the change once all four hosts pass group 7.
- If `nfs-user-homes` archives first, re-read its `modules/services/ldap.nix` documentation edits before applying group 5.
- Publish the `kubernetes/apps/auth/ldap` commit before 2.6: Flux deploys from the pushed line, and `wip:` commits are held back from it.
