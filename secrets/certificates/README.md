# Local Certificate Authority

This directory contains self-signed Certificate Authorities (CAs) and wildcard certificates for local `.lab` domains.

## Structure

```
ca/
├── da/                   # Dantooine datacenter
│   ├── ca.crt            # CA certificate (public, commit to git)
│   ├── ca.key.sops       # CA private key (encrypted with sops)
│   ├── wildcard.crt      # Wildcard certificate for *.da-*.lab (public, commit to git)
│   └── wildcard.key.sops # Wildcard private key (encrypted with sops)
└── en/                   # Endor datacenter
    ├── ca.crt
    ├── ca.key.sops
    ├── wildcard.crt
    └── wildcard.key.sops
```

## Generating Certificates

### For Dantooine (da)

```bash
uv run homelab generate da

# 2. Add public certificates to git (these are not secret)
git add secrets/certificates/da/{ca,wildcard}.crt

sops secrets/da.sops.yaml
# Add the following structure (paste key contents):
#
# certs:
#   lab:
#     key: |
#       -----BEGIN PRIVATE KEY-----
#       <contents of secrets/ca/da/wildcard.key>
#       -----END PRIVATE KEY-----
#     cert: |
#       -----BEGIN CERTIFICATE-----
#       <contents of secrets/ca/da/wildcard.crt>
#       -----END CERTIFICATE-----
#   ca:
#     key: |
#       -----BEGIN PRIVATE KEY-----
#       <contents of secrets/ca/da/ca.key>
#       -----END PRIVATE KEY-----

rm secrets/ca/da/ca.key secrets/ca/da/wildcard.key

git add secrets/da.sops.yaml
git commit -m "Add local CA certificates for Dantooine"
```

## NixOS Configuration

Add this to your system configuration (e.g., `systems/x86_64-linux/da-vcx-1/default.nix`):

```nix
{
  # Deploy wildcard certificate for Traefik
  sops.secrets."certs/lab/key" = {
    owner = "traefik";
    group = "traefik";
    mode = "0400";
  };
  sops.secrets."certs/lab/cert" = {
    owner = "traefik";
    group = "traefik";
    mode = "0444";
  };

  # Add CA to system trust store (so all apps trust your local domains)
  security.pki.certificates = [
    (builtins.readFile ../../secrets/ca/da/ca.crt)
  ];
}
```

Then Traefik can reference the certificates at:

- Private key: `config.sops.secrets."certs/lab/key".path`
- Certificate: `config.sops.secrets."certs/lab/cert".path`

## Verifying Certificates

```bash
# Verify Dantooine certificates
uv run homelab-ca verify da

# Verify Endor certificates
uv run homelab-ca verify en
```

## Certificate Rotation

When certificates are nearing expiration (shown by the `verify` command):

1. Generate new certificates with `--force` flag:

   ```bash
   uv run homelab-ca generate da --force
   ```

2. Follow the encryption and git steps above

3. Deploy the new certificates by rebuilding your systems:
   ```bash
   just switch
   ```

## Installing CA on Devices

### Automatic (Nix-managed systems)

The CA certificate is automatically installed on:

- **NixOS systems**: via `security.pki.certificates`
- **macOS systems**: via nix-darwin configuration

### Manual Installation

#### iOS/iPadOS

1. AirDrop `secrets/ca/<datacenter>/ca.crt` to your device
2. Open the file
3. Go to Settings → General → VPN & Device Management
4. Install the certificate
5. Go to Settings → General → About → Certificate Trust Settings
6. Enable trust for the certificate

#### Android

1. Transfer `secrets/ca/<datacenter>/ca.crt` to your device
2. Settings → Security → Install from storage
3. Select the CA certificate
4. Name it "Rebellion Homelab CA"

#### Windows

1. Transfer `secrets/ca/<datacenter>/ca.crt` to your computer
2. Double-click the certificate
3. Click "Install Certificate"
4. Select "Local Machine"
5. Choose "Place all certificates in the following store"
6. Select "Trusted Root Certification Authorities"
7. Complete the wizard

#### Linux (non-NixOS)

```bash
# Debian/Ubuntu
sudo cp secrets/ca/<datacenter>/ca.crt /usr/local/share/ca-certificates/rebellion-homelab-ca.crt
sudo update-ca-certificates

# RHEL/Fedora
sudo cp secrets/ca/<datacenter>/ca.crt /etc/pki/ca-trust/source/anchors/rebellion-homelab-ca.crt
sudo update-ca-trust
```

## Certificate Details

- **CA Certificate**: Valid for 10 years
- **Wildcard Certificate**: Valid for ~2 years (825 days)
- **Algorithm**: RSA with SHA-256
- **Key Sizes**:
  - CA: 4096 bits
  - Wildcard: 2048 bits

## Covered Domains

### Dantooine (da)

- `*.da-vcx-1.lab`
- `*.da-vcx-2.lab`
- `*.da-vcx-3.lab`

### Endor (en)

- `*.en-t65-1.lab`
