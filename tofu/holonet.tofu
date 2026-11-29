data "sops_file" "topology" {
  source_file = "${path.root}/secrets/topology.sops.yaml"
}

data "toml_file" "topology" {
  input = file("${path.root}/topology.toml")
}

locals {
  topology = data.toml_file.topology.content

  vlans = local.topology.vlans

  dcs = toset([for k, _ in local.topology.network : split("-", k)[0]])

  # Shared `vlans` / `k8s` with `networks.<dc>` merged over them. A DC that
  # differs nowhere needs no `networks` entry at all.
  #
  # Every VLAN gets `isolated` (default false) and none keeps `sites`: the
  # module's `role == "router" ? local.vlans : {}` conditionals type-check only
  # while all VLANs share one shape.
  vlans-for = {
    for dc in local.dcs : dc => {
      for k, v in local.topology.vlans : k => merge(
        { isolated = false },
        { for attr, val in v : attr => val if attr != "sites" },
        try(local.topology.networks[dc][k], {}),
      ) if contains(try(v.sites, [dc]), dc)
    }
  }

  k8s-for = { for dc in local.dcs : dc => local.topology.networks[dc].k8s }

  # Consumed by the ZeroTier network's managed routes: each DC's lab, reached
  # via that DC's relay01 overlay address.
  lab-routes = {
    for dc in local.dcs : dc => {
      target = local.topology.networks[dc].lab.cidr
      via    = local.topology.network["${dc}-relay01"].ip
    }
  }

  isolated-routes = merge([
    for dc in local.dcs : {
      for k, v in local.vlans-for[dc] : "${dc}-${k}" => {
        target = v.cidr
        via    = local.topology.network["${dc}-relay01"].ip
      } if v.isolated && can(local.topology.vlans[k].sites)
    }
  ]...)

  catalog = {
    vlans-for    = local.vlans-for
    k8s-for      = local.k8s-for
    lan-supernet = "10.0.0.0/8"

    holonet-subnets       = local.topology.subnets
    holonet-wg-config-for = local.holonet-wg-config-for
    holonet-mgmt-ip-for   = local.holonet-peer-mgmt-ip

    zerotier-network-id = zerotier_network.holonet.id

    root-domain = local.domain.root

    certificates = {
      holonet = {
        crt = data.sops_file.topology.data["holonet.crt"]
        key = data.sops_file.topology.data["holonet.key"]
      }
    }
  }

  mgmt-base = join(".", slice(split(".", cidrhost(local.vlans.mgmt.cidr, 0)), 0, 3))

  holonet = {
    port    = local.topology.listen-port
    subnets = local.topology.subnets

    relays = {
      for relay-key, relay in local.topology.network : relay-key => {
        ip     = relay.ip
        pubkey = relay.public
        ddns   = relay.ddns
      }
    }

    clients = {
      for client-key, client in local.topology.clients : client-key => {
        ip     = client.ip
        pubkey = try(client.public, null)
      }
    }
  }

  holonet-is-public-routable = {
    for k, _ in local.topology.network : k => endswith(k, "-relay01")
  }

  holonet-client-home-relay = {
    for cname, _ in local.topology.clients : cname =>
    "${split("-", cname)[0]}-relay01"
  }

  holonet-is-clients-gateway = {
    for rk, _ in local.topology.network : rk =>
    contains(values(local.holonet-client-home-relay), rk)
  }

  holonet-peer-mgmt-ip = {
    for k, _ in local.topology.network : k =>
    format("%s.%d", local.mgmt-base, tonumber(regex("[0-9]+$", k)))
  }

  holonet-wg-config-for = {
    for relay-key, _ in local.topology.network : relay-key => {
      address     = "${local.topology.network[relay-key].ip}/24"
      private-key = data.sops_file.topology.data["network.${relay-key}"]
      listen-port = local.topology.listen-port

      peers = merge(
        {
          for peer-key, peer in local.topology.network : peer-key => {
            public-key = peer.public
            allowed-address = local.holonet-is-clients-gateway[peer-key] ? (
              "${peer.ip}/32,${local.topology.subnets.clients}"
              ) : (
              "${peer.ip}/32"
            )
            endpoint-address = (
              split("-", peer-key)[0] == split("-", relay-key)[0] ? local.holonet-peer-mgmt-ip[peer-key] :
              local.holonet-is-public-routable[peer-key] ? peer.ddns :
              null
            )

            endpoint-port = (
              split("-", peer-key)[0] == split("-", relay-key)[0] ||
              local.holonet-is-public-routable[peer-key]
            ) ? local.topology.listen-port : null

            persistent-keepalive = (
              split("-", peer-key)[0] == split("-", relay-key)[0] ||
              local.holonet-is-public-routable[peer-key]
            ) ? "25s" : "0s"
            comment = "wg-holonet: peer ${peer-key}"
          } if peer-key != relay-key && peer.public != null
        },
        local.holonet-is-public-routable[relay-key] ? {
          for cname, client in local.topology.clients : cname => {
            public-key           = client.public
            allowed-address      = "${client.ip}/32"
            endpoint-address     = null
            endpoint-port        = null
            persistent-keepalive = "0s"
            comment              = "wg-holonet: client ${cname}"
          } if try(client.public, null) != null
        } : {}
      )

      routes = toset([
        for sk, sv in local.topology.subnets :
        sv if !startswith(relay-key, sk)
      ])
    }
  }
}

resource "cloudflare_dns_record" "holonet" {
  for_each = { for k, r in local.topology.network : k => r.ip }

  zone_id = data.cloudflare_zone.domain.id
  name    = "${each.key}.holonet"
  type    = "A"
  content = each.value
  ttl     = 300
  proxied = false # private IPs can't be proxied
  comment = "wg-holonet: ${each.key}"

  depends_on = [
    module.da-relay01,
    module.da-relay02,
    module.en-relay01,
  ]
}
