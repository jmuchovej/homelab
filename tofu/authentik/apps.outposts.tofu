locals {
  # An outpost can only reach workloads in the cluster it is deployed into, so
  # providers are grouped by SITE as well as type: an app at en whose provider
  # sat on da's outpost would be proxied by a pod that cannot route to it.
  outpost-types = ["proxy", "ldap", "radius"]

  # A frozen app may name several `sites`: its one provider is then served by
  # an outpost in each. Discovered apps never carry it and stay at `site`.
  app-sites = { for name, app in local.apps : name => try(app.sites, [app.site]) }

  outpost-sites = toset(flatten(values(local.app-sites)))

  outposts = {
    for pair in setproduct(local.outpost-sites, local.outpost-types) :
    "${pair[0]}-${pair[1]}" => {
      site = pair[0]
      type = pair[1]
      providers = [
        for name, app in module.authentik-app :
        app.provider_id
        if local.apps[name].type == pair[1] && contains(local.app-sites[name], pair[0])
      ]
    }
  }

  # An outpost with nothing to serve is not created at all — authentik would
  # otherwise deploy an idle pod into that cluster.
  active-outposts = { for k, o in local.outposts : k => o if length(o.providers) > 0 }
}

# A local service connection lets authentik deploy and manage the outpost
# workloads itself, so no outpost tokens or manifests are handled here.
resource "authentik_service_connection_kubernetes" "local" {
  name  = "local-cluster"
  local = true
}

# The same mechanism aimed at another cluster's API. An app at a remote site
# then authenticates against an outpost deployed INTO that site, rather than
# needing an authentik of its own — which would mean a second database, and
# so a second signing keypair.
data "authentik_service_connection_kubernetes" "offline" {
  for_each = var.offline-remote-clusters

  # must match the `name` of the `remote` connection below
  name = "${each.value}-cluster"
}

resource "authentik_service_connection_kubernetes" "remote" {
  for_each = var.remote-clusters

  name = "${each.value}-cluster"
  kubeconfig = (
    contains(var.offline-remote-clusters, each.value)
    ? data.authentik_service_connection_kubernetes.offline[each.value].kubeconfig
    : var.remote-cluster-kubeconfigs[each.value]
  )
}

resource "authentik_outpost" "site" {
  for_each = local.active-outposts

  # The NAME decides the deployed object names (`ak-outpost-<slug>`), which
  # every SecurityPolicy and HTTPRoute references. The site authentik runs in
  # keeps the bare name so those references hold; only remote sites are
  # prefixed, and each cluster points at its own via ${AK_OUTPOST_PROXY}.
  name = (
    contains(var.remote-clusters, each.value.site)
    ? "${upper(each.value.site)} ${title(each.value.type)}"
    : title(each.value.type)
  )
  type = each.value.type

  # `local` for the site authentik itself runs in; every other site is reached
  # through its remote connection.
  service_connection = (
    contains(var.remote-clusters, each.value.site)
    ? authentik_service_connection_kubernetes.remote[each.value.site].id
    : authentik_service_connection_kubernetes.local.id
  )

  config = jsonencode({
    # Outposts always phone HOME — authentik core is single-site, so this
    # stays the primary's URL even for an outpost running elsewhere.
    "authentik_host" : "https://id.${var.domain.root}",
    "authentik_host_insecure" : false,
    "authentik_host_browser" : "https://id.${var.domain.root}",
    "log_level" : "info",
  })

  protocol_providers = each.value.providers
}
