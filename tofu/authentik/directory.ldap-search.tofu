resource "authentik_rbac_role" "ldap-search" {
  name = "LDAP Search: Compute"
}

resource "authentik_rbac_permission_role" "ldap-search" {
  role       = authentik_rbac_role.ldap-search.id
  model      = "authentik_providers_ldap.ldapprovider"
  permission = "authentik_providers_ldap.search_full_directory"
  object_id  = module.authentik-app["compute"].provider_id
}

resource "authentik_user" "ldap-search" {
  # Hosts are built with this name in their bind DN
  # (`cn=ldap-compute,ou=users,dc=compute`): renaming it breaks them.
  username = "ldap-compute"
  name     = "LDAP Search: Compute"
  type     = "service_account"
  path     = "goauthentik.io/service-accounts"
  roles    = [authentik_rbac_role.ldap-search.id]
}

resource "authentik_token" "ldap-search" {
  identifier  = "ldap-compute-bind"
  user        = tonumber(authentik_user.ldap-search.id)
  description = "Bind credential SSSD uses to search the directory"
  intent      = "app_password"
  expiring    = false
  # Keep off: turning it on writes the credential into state.
  retrieve_key = false
}

resource "authentik_policy_binding" "ldap-search" {
  target = module.authentik-app["compute"].uuid
  user   = tonumber(authentik_user.ldap-search.id)
  order  = 300
}
