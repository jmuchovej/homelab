#!/usr/bin/env python3
# One-shot migration: per-DC self-signed CAs → unified root → per-DC intermediates → leaves.
#
# Writes to secrets/certificates/:
#   root.crt + root.key
#   {da,en}/intermediate.crt + intermediate.key
#   {da,en}/wildcard.crt + wildcard.key
#   {da,en}/fullchain.crt          (leaf + intermediate, for traefik)
#
# .key files are gitignored — paste them into sops, then delete from disk.
# Run from repo root:  uv run scripts/migrate-pki.py

from datetime import UTC, datetime
from pathlib import Path
from typing import Annotated

import typer
from cryptography import x509
from cryptography.hazmat.primitives.serialization import Encoding
from cryptography.x509 import Certificate
from rich.panel import Panel
from typer import Option

from homelab.tools import console, display_certificate_info, gen_key, root_dir
from homelab.tools._certs import _attrs, _builder, save_cert, save_priv_key

DATACENTERS = ["da", "en"]
ROOT_VALIDITY_DAYS = 365 * 20
INTERMEDIATE_VALIDITY_DAYS = 365 * 5
LEAF_VALIDITY_DAYS = 825
HOSTS_DIR = Path("src/modules/hosts")


def discover_hosts(repo_root: Path) -> dict[str, list[str]]:
    by_dc: dict[str, list[str]] = {}
    for nix_file in (repo_root / HOSTS_DIR).glob("*.nix"):
        stem = nix_file.stem
        if "-" not in stem:
            continue
        dc = stem.split("-", 1)[0]
        by_dc.setdefault(dc, []).append(stem)
    return {dc: sorted(hosts) for dc, hosts in by_dc.items()}


def _ca_key_usage() -> x509.KeyUsage:
    return x509.KeyUsage(
        digital_signature=False,
        key_cert_sign=True,
        crl_sign=True,
        key_encipherment=False,
        content_commitment=False,
        data_encipherment=False,
        key_agreement=False,
        encipher_only=False,
        decipher_only=False,
    )


def gen_root_ca(key, t1: datetime, days: int) -> Certificate:
    # pathlen=1 → root can sign intermediates that sign leaves
    name = x509.Name(_attrs("Rebellion Root CA"))
    extensions = [
        (x509.BasicConstraints(ca=True, path_length=1), True),
        (_ca_key_usage(), True),
        (x509.SubjectKeyIdentifier.from_public_key(key.public_key()), False),
    ]
    return _builder(name, name, key, key, t1, days, extensions)


def gen_intermediate_ca(
    key,
    root_cert: Certificate,
    root_key,
    datacenter: str,
    t1: datetime,
    days: int,
) -> Certificate:
    # pathlen=0 → can only sign end-entity certs, not further CAs
    subject = x509.Name(_attrs(f"Rebellion {datacenter.upper()} Intermediate CA"))
    extensions = [
        (x509.BasicConstraints(ca=True, path_length=0), True),
        (_ca_key_usage(), True),
        (x509.SubjectKeyIdentifier.from_public_key(key.public_key()), False),
        (
            x509.AuthorityKeyIdentifier.from_issuer_public_key(root_key.public_key()),
            False,
        ),
    ]
    return _builder(subject, root_cert.subject, key, root_key, t1, days, extensions)


def gen_leaf(
    key,
    intermediate: Certificate,
    intermediate_key,
    hosts: list[str],
    t1: datetime,
    days: int,
    suffix: str = "lab",
) -> Certificate:
    san_entries: list[x509.DNSName] = []
    for host in hosts:
        san_entries.append(x509.DNSName(f"*.{host}.{suffix}"))
        san_entries.append(x509.DNSName(f"{host}.{suffix}"))

    cn = f"*.{hosts[0]}.{suffix}"
    subject = x509.Name(_attrs(cn))

    extensions = [
        (x509.SubjectAlternativeName(san_entries), False),
        (x509.BasicConstraints(ca=False, path_length=None), True),
        (
            x509.KeyUsage(
                digital_signature=True,
                key_cert_sign=False,
                crl_sign=False,
                key_encipherment=True,
                content_commitment=True,
                data_encipherment=True,
                key_agreement=False,
                encipher_only=False,
                decipher_only=False,
            ),
            True,
        ),
        (x509.SubjectKeyIdentifier.from_public_key(key.public_key()), False),
        (
            x509.AuthorityKeyIdentifier.from_issuer_public_key(
                intermediate_key.public_key()
            ),
            False,
        ),
    ]
    return _builder(
        subject, intermediate.subject, key, intermediate_key, t1, days, extensions
    )


def write_fullchain(leaf: Certificate, intermediate: Certificate, path: Path) -> None:
    blob = leaf.public_bytes(Encoding.PEM) + intermediate.public_bytes(Encoding.PEM)
    path.write_bytes(blob)
    path.chmod(0o644)


def main(
    force: Annotated[
        bool, Option("-f", "--force", help="Overwrite existing certificate material")
    ] = False,
) -> None:
    here = root_dir()
    cert_dir = here / "secrets" / "certificates"
    cert_dir.mkdir(parents=True, exist_ok=True)

    root_key_file = cert_dir / "root.key"
    root_crt_file = cert_dir / "root.crt"
    if root_key_file.exists() and not force:
        console.print(
            f"[yellow]Root CA key already exists at[/yellow] {root_key_file}\n"
            "Re-run with [cyan]--force[/cyan] to overwrite."
        )
        raise typer.Exit(1)

    t1 = datetime.now(UTC)

    console.print(Panel.fit("[bold green]Generating root CA[/bold green]"))
    root_key = gen_key(4096)
    root_cert = gen_root_ca(root_key, t1, ROOT_VALIDITY_DAYS)
    save_priv_key(root_key, root_key_file)
    save_cert(root_cert, root_crt_file)
    display_certificate_info(root_cert, "Root CA")
    console.print()

    discovered = discover_hosts(here)
    for dc in DATACENTERS:
        hosts = discovered.get(dc, [])
        if not hosts:
            console.print(
                f"[yellow]Skipping {dc}:[/yellow] no hosts found under {HOSTS_DIR}"
            )
            continue

        dc_dir = cert_dir / dc
        dc_dir.mkdir(parents=True, exist_ok=True)

        console.print(
            Panel.fit(
                f"[bold cyan]Generating {dc.upper()} intermediate + leaf[/bold cyan]\n"
                f"hosts: {', '.join(hosts)}"
            )
        )

        int_key = gen_key(4096)
        int_cert = gen_intermediate_ca(
            int_key, root_cert, root_key, dc, t1, INTERMEDIATE_VALIDITY_DAYS
        )
        save_priv_key(int_key, dc_dir / "intermediate.key")
        save_cert(int_cert, dc_dir / "intermediate.crt")
        display_certificate_info(int_cert, f"{dc.upper()} Intermediate CA")
        console.print()

        leaf_key = gen_key(2048)
        leaf_cert = gen_leaf(leaf_key, int_cert, int_key, hosts, t1, LEAF_VALIDITY_DAYS)
        save_priv_key(leaf_key, dc_dir / "wildcard.key")
        save_cert(leaf_cert, dc_dir / "wildcard.crt")
        write_fullchain(leaf_cert, int_cert, dc_dir / "fullchain.crt")
        display_certificate_info(leaf_cert, f"{dc.upper()} Wildcard Leaf")
        console.print()

    _print_next_steps(cert_dir.relative_to(here))


def _print_next_steps(rel: Path) -> None:
    msg = f"""[bold]1.[/bold] Create [cyan]secrets/root.sops.yaml[/cyan] (john-only).
   Add the .sops.yaml creation rule first, then:

     [yellow]sops secrets/root.sops.yaml[/yellow]

   Paste:
     [dim]root-ca:
       key: |
         <contents of {rel}/root.key>[/dim]

[bold]2.[/bold] Update each per-DC sops file:

     [yellow]sops secrets/da.sops.yaml[/yellow]   # and again for en

   Replace under [yellow]certs:[/yellow] —
     [yellow]lab.key:[/yellow]          <contents of {rel}/<dc>/wildcard.key>
     [yellow]lab.crt:[/yellow]          <contents of {rel}/<dc>/fullchain.crt>  [bold red](leaf + intermediate)[/bold red]
     [yellow]intermediate.key:[/yellow] <contents of {rel}/<dc>/intermediate.key>

   Then [bold]remove[/bold] the old [yellow]ca.key[/yellow] entry — it's superseded.

[bold]3.[/bold] Store an encrypted copy of [cyan]{rel}/root.key[/cyan] in 1Password
   ("Rebellion Root CA private key").

[bold]4.[/bold] DELETE all .key files from disk:

     [yellow]rm {rel}/root.key \\
        {rel}/da/{{wildcard,intermediate}}.key \\
        {rel}/en/{{wildcard,intermediate}}.key[/yellow]

[bold]5.[/bold] Rebuild affected hosts:  [yellow]just switch[/yellow]
"""
    console.print(Panel(msg, title="✨ Next Steps", border_style="green"))


if __name__ == "__main__":
    typer.run(main)
