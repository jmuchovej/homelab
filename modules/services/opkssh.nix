{
  __findFile,
  denTest,
  lib,
  ...
}:
let
  aspect.nixos =
    {
      config,
      host,
      lib,
      pkgs,
      ...
    }:
    let
      cfg = config.services.opkssh;

      issuer = "https://id.${host.domain}/application/o/opkssh-oauth/";
      client-id = "opkssh";
      cache-dir = "/var/cache/opkssh";

      policy = pkgs.callPackage ./_opkssh-policy.nix {
        inherit issuer client-id;
        inherit (host.login) groups;
        local-users = lib.attrNames config.users.users;
      };

      # Not optional: without `stat` on PATH opkssh refuses every plugin under sshd.
      package = pkgs.symlinkJoin {
        inherit (pkgs.opkssh) pname version meta;
        paths = [ pkgs.opkssh ];
        nativeBuildInputs = [ pkgs.makeBinaryWrapper ];
        postBuild = ''
          wrapProgram $out/bin/opkssh --prefix PATH : ${lib.makeBinPath [ pkgs.coreutils ]}
        '';
      };
    in
    {
      services.opkssh = {
        enable = true;
        inherit package;
        providers.authentik = {
          inherit issuer;
          clientId = client-id;
          lifetime = "24h";
        };
      };

      # sshd tries key files before `opkssh verify`: a home-directory key would skip authentik.
      services.openssh.authorizedKeysInHomedir = false;

      system.build.opkssh-policy = policy;

      environment.etc = {
        "opk/policy.d/authentik.yml" = {
          mode = "0640";
          inherit (cfg) group;
          text = ''
            name: authentik directory users
            command: ${lib.getExe policy}
          '';
        };

        "opk/config.yml" = {
          mode = "0640";
          inherit (cfg) group;
          text = ''
            cache:
              base_dir: ${cache-dir}
              max_age: 1h
              fallback_max_age: 24h
          '';
        };
      };

      systemd.tmpfiles.settings."10-opkssh" = {
        ${cache-dir}.d = {
          mode = "0700";
          inherit (cfg) user group;
        };
        "/var/log/opkssh.log".f = {
          mode = "0660";
          user = "root";
          inherit (cfg) group;
        };
      };

      systemd.services.opkssh-cache-clean = {
        description = "Remove expired opkssh signing-key cache entries";
        startAt = "daily";
        serviceConfig = {
          Type = "oneshot";
          User = cfg.user;
          Group = cfg.group;
          ExecStart = "${lib.getExe package} cache clean";
        };
      };
    };
in
{
  rbn.services._.opkssh = aspect // {
    includes = [ <rbn/services/ldap> ];
  };

  flake.tests.services.opkssh.test-sign-in-follows-host-groups = denTest (
    { igloo, iceberg, ... }:
    let
      policy = igloo.system.build.opkssh-policy.text;
    in
    {
      den.schema.host.options = {
        domain = lib.mkOption { default = "example.org"; };
        login.groups = lib.mkOption { default = [ ]; };
      };

      den.hosts.x86_64-linux.igloo = {
        login.groups = [
          "a"
          "b"
        ];
        users.tux = { };
      };
      den.hosts.x86_64-linux.iceberg.users.tux = { };

      den.aspects.igloo.includes = [
        aspect
        { nixos.users.users.keeper.isNormalUser = true; }
      ];

      expr = {
        providers = lib.mapAttrsToList (_: p: "${p.issuer} ${p.clientId} ${p.lifetime}") (
          igloo.services.opkssh.providers
        );
        authorizations = igloo.services.opkssh.authorizations;
        command = igloo.services.openssh.authorizedKeysCommand;
        home-keys = igloo.services.openssh.authorizedKeysInHomedir;
        cache = igloo.environment.etc."opk/config.yml".text;
        policy-names-groups = lib.hasInfix ''["a","b"]'' policy;
        policy-refuses-local = lib.hasInfix "keeper" policy;
        absent = {
          enabled = iceberg.services.opkssh.enable;
          plugin = iceberg.environment.etc ? "opk/policy.d/authentik.yml";
          cache = iceberg.environment.etc ? "opk/config.yml";
        };
      };

      expected = {
        providers = [ "https://id.example.org/application/o/opkssh-oauth/ opkssh 24h" ];
        authorizations = [ ];
        command = "/run/wrappers/bin/opkssh verify %u %k %t";
        home-keys = false;
        cache = ''
          cache:
            base_dir: /var/cache/opkssh
            max_age: 1h
            fallback_max_age: 24h
        '';
        policy-names-groups = true;
        policy-refuses-local = true;
        absent = {
          enabled = false;
          plugin = false;
          cache = false;
        };
      };
    }
  );
}
