locals {
  relay-counter = tonumber(regex("[0-9]+$", var.relay))

  # A switch carries an isolated VLAN at L2 only: an address there is a second,
  # unfiltered gateway out of it.
  vlan-interfaces = {
    for k, v in local.vlans : k => v
    if var.role == "router" || !v.isolated
  }

  vlan-mask-bits = { for k, v in local.vlans : k => split("/", v.cidr)[1] }

  vlan-ip-assignments = merge(
    {
      mgmt = {
        address = local.mgmt-ip
        network = cidrhost(local.mgmt-ip, 0)
      }
    },
    {
      for k, v in local.vlan-interfaces : k => {
        address = (
          var.role == "router"
          ? "${v.gateway}/${local.vlan-mask-bits[k]}"
          : "${cidrhost(v.cidr, local.relay-counter)}/${local.vlan-mask-bits[k]}"
        )
        network = cidrhost(v.cidr, 0)
      } if k != "mgmt"
    }
  )
}

resource "routeros_interface_vlan" "vlan" {
  for_each = local.vlan-interfaces

  interface = routeros_interface_bridge.bridge.name
  name      = each.value.name
  vlan_id   = each.value.vlan_id
  comment   = each.value.comment
}

resource "routeros_interface_list" "wan" {
  name    = "WAN"
  comment = "defconf"
}

resource "routeros_interface_list" "vlan" {
  name = "VLAN"
}

resource "routeros_interface_list" "lan" {
  name    = "LAN"
  comment = "defconf"

  lifecycle {
    ignore_changes = [exclude]
  }
}

resource "routeros_interface_list_member" "bridge-in-lan" {
  list      = routeros_interface_list.lan.name
  interface = routeros_interface_bridge.bridge.name
  comment   = "defconf"
}

resource "routeros_interface_list_member" "wan-uplink" {
  list      = routeros_interface_list.wan.name
  interface = var.wan-port
  comment   = "defconf"
}

resource "routeros_interface_list_member" "vlan-members" {
  for_each = local.vlan-interfaces

  list      = routeros_interface_list.vlan.name
  interface = routeros_interface_vlan.vlan[each.key].name
}

resource "routeros_ip_pool" "vlan" {
  for_each = var.role == "router" ? local.vlans : {}

  name    = "pool${each.value.id}"
  ranges  = each.value.ranges
  comment = each.value.comment

  # If the VLAN's primary address fails to set, the address pool shouldn't be
  # updated. (Since this will cause leases to mismatch the actual target IP.)
  depends_on = [routeros_ip_address.vlan_primary]
}

# Until terraform-routeros#944 is resolved, this can't be altered once set via
# `tofu`. RouterOS returns `vrf` as read-only and provider 1.99.1 echoes it back
# on update – the REST API answers 400 "unknown parameter vrf".
# NOTE: Update fails *and* the provider still writes the new value into state.
# NOTE: This must be PATCHead by hand OR `tofu apply -replace=`.
resource "routeros_ip_address" "vlan_primary" {
  for_each = local.vlan-ip-assignments

  address   = each.value.address
  interface = routeros_interface_vlan.vlan[each.key].name
  network   = each.value.network
  comment   = local.vlans[each.key].comment
}

resource "routeros_ip_address" "extra" {
  for_each = var.extra-addrs

  address   = each.value.address
  interface = each.value.interface
  network   = each.value.network
  comment   = each.value.comment
}
