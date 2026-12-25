{ inputs, ... }:
let
  base-dn = "dc=compute";

  mk-access-filter =
    groups:
    let
      member-of = group: "(memberOf=cn=${group},ou=groups,${base-dn})";
    in
    "(&(ak-active=true)(|${builtins.concatStringsSep "" (map member-of groups)}))";
in
{
  den.schema.host = { lib, ... }: {
    options.login =
      let
        inherit (lib) mkOption;
        inherit (lib.types) listOf str;
      in
      {
        groups = mkOption {
          type = listOf str;
          default = [ "compute" ];
          description = "Directory groups whose members may sign in to this host.";
        };
        escalation-groups = mkOption {
          type = listOf str;
          default = [ "compute-manager" ];
          description = "Directory groups whose members may become root on this host without a password.";
        };
      };
  };

  rbn.services._.ldap.nixos =
    {
      config,
      host,
      lib,
      pkgs,
      ...
    }:
    let
      topology = lib.importTOML "${inputs.self}/topology.toml";

      server = "ldap.holonet.${host.domain}";
      root-ca = pkgs.writeText "rebellion-root-ca.crt" (
        builtins.readFile (lib.rbn.get-file "secrets/certificates/root.crt")
      );

      escalation = host.login.escalation-groups;
    in
    {
      sops.secrets."ldap" = {
        sopsFile = "${inputs.self}/secrets/secrets.sops.yaml";
      };

      environment.systemPackages = [ pkgs.sssd ];

      services.nscd.enableNsncd = true;

      networking.hosts.${topology.networks.${host.datacenter}.k8s.ldap} = [ server ];

      security.doas.extraRules = lib.mkIf (escalation != [ ]) [
        {
          groups = escalation;
          noPass = true;
        }
      ];
      security.sudo.extraRules = lib.mkIf (escalation != [ ]) [
        {
          groups = escalation;
          commands = [
            {
              command = "ALL";
              options = [ "NOPASSWD" ];
            }
          ];
        }
      ];

      # Configure some "autohomedir" things for PAM
      security.pam.services = {
        sshd = {
          makeHomeDir = true;
          sssdStrictAccess = true;
          unixAuth = lib.mkForce true;
        };
        login = {
          makeHomeDir = true;
          sssdStrictAccess = true;
          unixAuth = lib.mkForce true;
        };
      };

      services.sssd = {
        enable = true;
        environmentFile = config.sops.secrets."ldap".path;
        settings = {
          sssd = {
            config_file_version = 2;
            reconnection_retries = 3;
            services = "nss, pam";
            domains = "my-domain";
          };

          nss = {
            filter_groups = "root";
            filter_users = "root,lab";
            reconnection_retries = 3;
          };

          pam.reconnection_retries = 3;

          "domain/my-domain" = {
            enumerate = true;
            auto_private_groups = true;

            id_provider = "ldap";
            access_provider = "ldap";
            # `none`, not `ldap`: no host may check a directory password.
            auth_provider = "none";
            chpass_provider = "none";
            sudo_provider = "none";

            ldap_uri = "ldaps://${server}:636";
            ldap_schema = "rfc2307bis";
            ldap_search_base = base-dn;
            ldap_user_search_base = "ou=users,${base-dn}";
            ldap_group_search_base = "ou=groups,${base-dn}";

            ldap_user_object_class = "user";
            ldap_user_name = "cn";
            fallback_homedir = "/home/%u";
            ldap_user_home_directory = "/home/%u";
            ldap_user_shell = "/run/current-system/sw/bin/zsh";
            default_shell = "/run/current-system/sw/bin/zsh";
            ldap_group_object_class = "group";
            ldap_group_name = "cn";
            ldap_group_uuid = "uid";

            ldap_access_order = "filter";
            ldap_access_filter = mk-access-filter host.login.groups;

            ldap_default_bind_dn = "cn=ldap-compute,ou=users,${base-dn}";
            ldap_default_authtok = "$LDAP_DEFAULT_AUTHTOK";
            ldap_default_authtok_type = "password";

            ldap_tls_cacert = "${root-ca}";
            ldap_tls_reqcert = "demand";
          };
        };
      };
    };

  flake.tests.services.ldap.test-access-filter-follows-host-groups = {
    expr = mk-access-filter [
      "a"
      "b"
    ];
    expected = "(&(ak-active=true)(|(memberOf=cn=a,ou=groups,dc=compute)(memberOf=cn=b,ou=groups,dc=compute)))";
  };
}
