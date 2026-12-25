# Spec Delta

## Purpose

Defines how people with authentik accounts sign in to NixOS hosts: where their identities come from, how SSH and privilege escalation authenticate and authorize them, and what keeps working when the directory or authentik is unreachable.

## ADDED Requirements

### Requirement: Directory identities resolve consistently on login hosts

A login host SHALL resolve every active directory user and group through the system's name service, with the same uid, gid, and group membership on every login host at every site.
The full set of directory users SHALL be enumerable on a login host.
A directory user's uid SHALL NOT change when the directory service is redeployed.

#### Scenario: Same identity on two hosts

- **WHEN** `getent passwd <user>` is run for one directory user on da-vcx-1 and on en-t65-1
- **THEN** both return the same uid, primary gid, and home path

#### Scenario: Enumeration lists directory users

- **WHEN** `getent passwd` is run on da-gr75
- **THEN** the output includes every active directory user alongside the local accounts

#### Scenario: Ownership agrees across an NFS mount

- **WHEN** a directory user creates a file in an NFS-mounted directory on da-vcx-1
- **THEN** `ls -l` on da-gr75 shows that file owned by the same user and group names, with the same numeric ids

#### Scenario: Group membership agrees on server and client

- **WHEN** `id <user>` is run for one directory user on da-gr75 and on da-vcx-1
- **THEN** both list the same groups with the same gids

#### Scenario: Redeploying the directory keeps uids

- **WHEN** the LDAP provider and its outposts are destroyed and recreated from tofu
- **THEN** each directory user's uid on the hosts equals the numeric owner of that user's existing NAS home

### Requirement: The directory connection is encrypted and server-authenticated

A login host SHALL reach the directory only over TLS and SHALL validate the server's certificate against a trust anchor it holds.
A host SHALL NOT send a bind credential or accept directory data over a connection whose certificate does not validate.

#### Scenario: Valid certificate

- **WHEN** a login host connects to its directory endpoint and the endpoint presents the expected certificate
- **THEN** identity lookups succeed

#### Scenario: Certificate does not validate

- **WHEN** the endpoint presents a certificate that is not issued by the host's trust anchor or does not match the endpoint's name
- **THEN** the host refuses the connection, sends no bind credential, and logs the validation failure

#### Scenario: No plaintext listener is used

- **WHEN** the host's directory client configuration is inspected
- **THEN** it names only an `ldaps://` endpoint and requires certificate validation

#### Scenario: The endpoint offers no plaintext port

- **WHEN** a machine on the lab network connects to a site's directory endpoint address on port 389
- **THEN** nothing accepts the connection

### Requirement: Host login does not depend on the cross-site overlay

Each login host SHALL use a directory endpoint inside its own site, and SSH sign-in SHALL verify against authentik at its public HTTPS address.
No step of resolving an identity or authenticating a session SHALL require ZeroTier, Tailscale, or any other cross-site overlay to be up.

#### Scenario: Overlay down at the remote site

- **WHEN** ZeroTier is stopped on en-t65-1 and a directory user who already holds a valid SSH sign-in key connects to it over its lab address
- **THEN** the session opens and the user's identity resolves

### Requirement: SSH sign-in for directory users uses the authentik web flow

A directory user SHALL obtain SSH access by completing authentik's web authentication flow, including a second factor, which yields an SSH key the host accepts for at most 24 hours.
Any authenticator the web flow accepts (Duo, TOTP, or a passkey) SHALL satisfy it.
A login host SHALL NOT admit a directory user over SSH by password, by a public key stored in the directory, or by a public key stored in that user's home directory.

#### Scenario: Sign-in with a passkey

- **WHEN** a directory user in an allowed group runs the sign-in command, completes the web flow with a passkey, and then runs `ssh <host>`
- **THEN** the session opens as that user without any further prompt

#### Scenario: Key has expired

- **WHEN** a directory user connects with a sign-in key issued more than 24 hours earlier
- **THEN** the host refuses the key and the user must complete the web flow again

#### Scenario: Directory-stored public key

- **WHEN** a directory user has an `sshPublicKey` attribute and connects with the matching private key without having signed in through the web flow
- **THEN** the host refuses the connection

#### Scenario: Key left in the home directory

- **WHEN** a directory user adds a public key to `~/.ssh/authorized_keys` during a session and later connects with the matching private key without having signed in through the web flow
- **THEN** the host refuses the connection

#### Scenario: Password over SSH

- **WHEN** a client offers password or keyboard-interactive authentication for a directory user
- **THEN** the host does not offer those methods

### Requirement: A sign-in credential opens only its owner's account

A login host SHALL accept an SSH sign-in key only for the account whose name equals the username authentik asserts in that key.
A sign-in key SHALL NOT open any account declared locally on the host, whatever username it asserts.

#### Scenario: Signing in as someone else

- **WHEN** a directory user holding a valid sign-in key runs `ssh <other-user>@<host>`
- **THEN** the host refuses the connection and logs the requested account and the asserted username

#### Scenario: Directory username collides with a local account

- **WHEN** a sign-in key asserts the username `lab` and is offered for the `lab` account
- **THEN** the host refuses the key, and `lab` remains reachable only through its static key

### Requirement: Host access is gated by group membership

Each login host SHALL declare the directory groups allowed to sign in, and SHALL admit a directory user only while that user is active and a member of at least one of them.
The host SHALL re-check this at every login, independently of what the sign-in key asserts.

#### Scenario: Member of an allowed group

- **WHEN** an active directory user in the host's allowed group signs in over SSH
- **THEN** the session opens

#### Scenario: Not a member

- **WHEN** an active directory user in none of the host's allowed groups completes the web flow and connects
- **THEN** the host refuses the session

#### Scenario: Membership removed

- **WHEN** a user is removed from every allowed group and the directory cache has refreshed
- **THEN** that user's next SSH login is refused, even with a sign-in key that has not yet expired

#### Scenario: Deactivated account

- **WHEN** a user is marked inactive in authentik
- **THEN** that user's next SSH login is refused

### Requirement: No host accepts a password for a directory user

A login host SHALL NOT authenticate a directory user by password on any surface, including the console.
The host SHALL NOT send a directory user's password to the directory, and SHALL NOT store one.

#### Scenario: Console login with the authentik password

- **WHEN** a directory user in an allowed group enters their correct authentik password at a host's console
- **THEN** the login is refused

#### Scenario: Escalation never prompts for a directory password

- **WHEN** a directory user outside the escalation groups runs `sudo true`
- **THEN** the command is refused without the host accepting that user's authentik password

### Requirement: Escalation is passwordless for designated groups only

Each login host SHALL declare the directory groups whose members may run commands as root, and SHALL let those members do so without a password prompt.
A directory user outside those groups SHALL NOT be able to escalate.

#### Scenario: Manager escalates

- **WHEN** a member of `compute-manager` runs `sudo true` in a directory session
- **THEN** the command succeeds without a prompt

#### Scenario: Non-manager is refused

- **WHEN** a directory user who is in an allowed login group but not in an escalation group runs `sudo true`
- **THEN** the command is refused

### Requirement: Local accounts and boot are independent of the directory

Accounts declared locally on a host SHALL authenticate, log in, and escalate exactly as they do without this capability, whether or not the directory and authentik are reachable.
A host's boot and activation SHALL NOT wait on, or fail because of, the directory or authentik.

#### Scenario: Break-glass with authentik down

- **WHEN** authentik and the directory endpoint are both unreachable
- **THEN** `lab` signs in over SSH with its static key within the normal connection time and can escalate

#### Scenario: Activation with the directory down

- **WHEN** the directory endpoint is unreachable and a new system generation is activated
- **THEN** activation completes and deploy-rs does not roll back

#### Scenario: Automated SSH is unaffected

- **WHEN** deploy-rs or a Nix remote build connects with its static key
- **THEN** the connection is accepted without contacting authentik

### Requirement: An outage never weakens authentication

When the directory or authentik is unreachable, a login host SHALL refuse the directory logins it cannot verify and SHALL NOT fall back to a weaker method.
Identities already cached on the host SHALL keep resolving so that file ownership and running sessions stay intact.

#### Scenario: New SSH sign-in during an authentik outage

- **WHEN** authentik is unreachable and a directory user without a currently valid sign-in key tries to connect
- **THEN** the connection is refused, and no password prompt is offered

#### Scenario: Cached identities during a directory outage

- **WHEN** the directory endpoint has been unreachable for an hour
- **THEN** `ls -l` in a directory user's home still shows user and group names, and that user's open sessions keep running

### Requirement: Valid sign-in keys survive a short authentik outage

While authentik is unreachable, a login host SHALL keep accepting SSH sign-in keys that have not expired, verifying them against authentik signing keys it fetched within the previous 24 hours.
A host SHALL NOT verify against signing keys fetched longer ago than that.
While authentik is reachable, a host SHALL NOT rely on signing keys fetched more than one hour earlier.

#### Scenario: Valid key during an outage

- **WHEN** authentik is unreachable and a directory user holding a sign-in key issued three hours ago connects to a host that verified a sign-in within the previous 24 hours
- **THEN** the session opens

#### Scenario: Host has no recent signing keys

- **WHEN** authentik is unreachable and the same user connects to a host that has verified no sign-in in the previous 24 hours
- **THEN** the connection is refused

#### Scenario: Signing key replaced while authentik is reachable

- **WHEN** authentik's signing key is replaced and a user signs in again and connects
- **THEN** the host fetches the new signing keys and the session opens on the first attempt

#### Scenario: Removed signing key ages out

- **WHEN** a signing key was removed from authentik more than one hour ago, authentik is reachable, and a key signed by the removed signing key is offered
- **THEN** the host refuses it
