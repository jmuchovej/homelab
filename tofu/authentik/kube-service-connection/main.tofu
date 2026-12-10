terraform {
  required_providers {
    kubernetes = { source = "hashicorp/kubernetes" }
    authentik  = { source = "goauthentik/authentik" }
  }
}

variable "datacenter" {
  type        = string
  description = "The datacenter this server belongs to"
}
variable "server" {
  type        = string
  description = "The ZeroTier address of this server"
}

data "kubernetes_secret_v1" "authentik-remote-en" {
  metadata {
    name      = "authentik-remote-cluster"
    namespace = "auth"
  }

  lifecycle {
    postcondition {
      condition     = self.data != null && lookup(self.data, "token", "") != ""
      error_message = <<-EOT
        No populated `authentik-remote-cluster` ServiceAccount token in en's
        `auth` namespace. Push the Kubernetes side and let Flux reconcile
        `apps/auth/remote-cluster` first — tofu reads this token, it cannot
        create it. Check with:
          kubectl --context en get secret authentik-remote-cluster -n auth
      EOT
    }
  }
}

locals {
  secrets = data.kubernetes_secret_v1.authentik-remote-en.data
}

resource "authentik_service_connection_kubernetes" "remote" {
  name = "${var.datacenter}-cluster"
  kubeconfig = jsonencode({
    apiVersion      = "v1"
    kind            = "Config"
    current-context = var.datacenter
    clusters = [{
      name = var.datacenter
      cluster = {
        server                     = "https://${var.server}:6443"
        certificate-authority-data = base64encode(secrets["ca.crt"])
      }
    }]
    users = [{
      name = "authentik"
      user = { token = secrets["token"] }
    }]
    contexts = [{
      name    = var.datacenter
      context = { cluster = var.datacenter, user = "authentik" }
    }]
  })
}
