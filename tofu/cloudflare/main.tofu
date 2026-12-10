terraform {
  required_providers {
    cloudflare = { source = "cloudflare/cloudflare" }
    sops       = { source = "carlpett/sops" }
  }
}

data "sops_file" "secrets" {
  source_file = "${path.root}/secrets/secrets.sops.yaml"
}

data "cloudflare_zone" "domain" {
  filter = {
    name = data.sops_file.secrets.data["domain"]
  }
}

locals {
  domain = {
    root = data.cloudflare_zone.domain.name
    da   = "da.${local.domain.root}"
    en   = "en.${local.domain.root}"
    holo = "holonet.${local.domain.root}"
  }
}
