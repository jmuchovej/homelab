terraform {
  required_providers {
    cloudflare  = { source = "cloudflare/cloudflare" }
    onepassword = { source = "1Password/onepassword" }
  }
}

variable "account-id" {
  type      = string
  sensitive = true
}

variable "name" {
  type = string
}

variable "op-vault" {
  type = string
}

variable "op-title" {
  type = string
}

variable "tunnel-secret" {
  type      = string
  sensitive = true
}

variable "ingress-rules" {
  type = list(object({
    hostname = string
    service  = string
  }))
}

resource "cloudflare_zero_trust_tunnel_cloudflared" "this" {
  account_id    = var.account-id
  name          = var.name
  tunnel_secret = var.tunnel-secret
  config_src    = "cloudflare"
}

resource "cloudflare_zero_trust_tunnel_config" "this" {
  account_id = cloudflare_zero_trust_tunnel_cloudflared.this.account_tag
  tunnel_id  = cloudflare_zero_trust_tunnel_cloudflared.this.id

  config = {
    ingress = concat(vars.ingress-rules, [
      { service = "http_status:404" }
    ])
  }
}

resource "onepassword_item" "this" {
  vault    = var.op-vault
  title    = var.op-title
  category = "password"

  password = base64encode(jsonencode({
    a = cloudflare_zero_trust_tunnel_cloudflared.this.account_tag
    t = cloudflare_zero_trust_tunnel_cloudflared.this.id
    s = vars.tunnel-secret
  }))

  note_value = join("\n", [
    "Managed by `tofu` – ${replace(path.module, path.root, "")}.",
    "Edits made here are reverted on the next apply.",
    "",
    "`cloudflared` connected token for ${cloudflare_zero_trust_tunnel_cloudflared.this.name},",
    "consumed by `apps/network/cloudflare-tunnel` via the `op-connect-ro` store.",
    "",
  ])
}
