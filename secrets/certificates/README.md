# Certificates for the MikroTik relays

A private root CA and the one wildcard certificate it signs.
These certificates are installed only on the MikroTik relays (`{da,en}-relay<N>`), which serve the wildcard on `www-ssl`.
Everything served through the Kubernetes gateway uses Let's Encrypt instead.

## What is here

- `root.crt` — the "Rebellion Root CA" certificate, valid until 2046-05-19.
- `wildcard.crt` — the relay certificate, signed by the root, valid until 2028-09-05.
  It covers `*.holonet.jm0.io`, `*.da.jm0.io`, `*.en.jm0.io`, and each of those apexes.
- `ca.crt` — a standalone self-signed CA certificate ("Rebellion  CA").
  It signed neither certificate above, and nothing reads it.
- `../certificates.sops.yaml` — the sops-encrypted `wildcard.key`.

The root's private key is not in this repository; it is kept in 1Password.

## How the relays get it

The pair the relays receive is not read from this directory: it is `holonet.crt` and `holonet.key` in `secrets/topology.sops.yaml`.

- OpenTofu imports that pair onto every relay as the RouterOS certificate `holonet` and assigns it to `www-ssl` (`tofu/mikrotik/system.tofu`).
- First boot does the same: `just bootstrap mikrotik upload` copies the pair to the device and `bootstrap/mikrotik/rbn-bootstrap.rsc` imports it.

Keep `wildcard.crt` identical to `holonet.crt`.
It is the public copy, tracked so the names and dates can be read without decrypting anything.

## Who trusts it

Clients verify the relays against `root.crt`.

- The devshell appends it to the CA bundle it exports as `SSL_CERT_FILE` (`modules/devshell/shells.nix`).
  That is what lets the `routeros` OpenTofu provider and `just bootstrap mikrotik wait` validate TLS.
- NixOS hosts add it to the system trust store (`modules/system/security/certificates.nix`).

Removing or renaming `root.crt` breaks both.

## Checking expiry

```sh
openssl x509 -in secrets/certificates/wildcard.crt -noout -subject -issuer -enddate
openssl x509 -in secrets/certificates/root.crt -noout -subject -enddate
```

## Re-issuing the relay certificate

Do this before the current certificate expires.
The `routeros` provider verifies TLS against it, so an expired certificate blocks the very apply that would replace it.

Work in a temporary directory outside the repository, holding a copy of `root.crt` and the root's private key from 1Password as `root.key`.

1. Describe the certificate's extensions in `wildcard.ext`:

   ```
   basicConstraints = critical, CA:FALSE
   keyUsage = critical, digitalSignature, nonRepudiation, keyEncipherment, dataEncipherment
   subjectAltName = DNS:*.holonet.jm0.io, DNS:holonet.jm0.io, DNS:*.da.jm0.io, DNS:da.jm0.io, DNS:*.en.jm0.io, DNS:en.jm0.io
   ```

2. Create a key and a signing request, sign the request with the root, and check the result:

   ```sh
   openssl req -new -newkey rsa:2048 -nodes -keyout wildcard.key -out wildcard.csr -subj "/C=US/ST=Homelab/L=Homelab/O=Rebellion Homelab/CN=*.holonet.jm0.io"
   openssl x509 -req -in wildcard.csr -CA root.crt -CAkey root.key -CAcreateserial -days 825 -sha256 -extfile wildcard.ext -out wildcard.crt
   openssl verify -CAfile root.crt wildcard.crt
   ```

3. Store the new pair in `secrets/topology.sops.yaml` as `holonet.crt` and `holonet.key`, and replace `secrets/certificates/wildcard.crt` with the new certificate.
4. Plan and apply the OpenTofu configuration (`just tofu::plan`, then `just tofu::apply`) so each relay receives it.
5. Delete the temporary directory.
