{ self, ... }: {
  perSystem =
    {
      config,
      inputs',
      lib,
      pkgs,
      ...
    }:
    let
      formatting = import ./_formatter.nix { inherit lib pkgs self; };

      # Bundle system CA certs with homelab CA for SSL trust
      caBundle =
        let
          homelabCA = "${self}/secrets/certificates/root.crt";
          systemCerts = "${pkgs.cacert}/etc/ssl/certs/ca-bundle.crt";
        in
        pkgs.runCommand "ca-bundle-with-homelab" { } ''
          cat ${systemCerts} > $out
          echo "" >> $out
          cat ${homelabCA} >> $out
        '';

      nushell-plugged =
        let
          inherit (pkgs.lib) getExe concatMapStringsSep;
          plugins = with pkgs.nushellPlugins; [
            formats
            gstat
            polars
            query
          ];
        in
        pkgs.writeShellScriptBin "nu" ''
          exec ${getExe pkgs.nushell} --plugins '[${concatMapStringsSep " " getExe plugins}]' "$@"
        '';

      openspec = inputs'.llm-agents.packages.openspec;
    in
    {
      formatter = formatting.treefmt;
      checks.treefmt = formatting.check;

      devShells.default = pkgs.mkShell {
        packages = with pkgs; [
          # Nix workflows
          nh
          cachix
          nix-output-monitor
          nix-tree
          nix-diff
          inputs'.nix-unit.packages.default

          # VCS / repo tooling
          git
          jujutsu
          just

          formatting.treefmt

          # Pre-commit
          prek
          zizmor

          # Secrets
          sops
          age
          ssh-to-age
          ssh-to-pgp
          mkpasswd
          gum
          # mints Syncthing device identities (`just secrets syncthing-identity`)
          syncthing

          # Service mesh
          openbao

          # IaC / deploy
          opentofu
          deploy-rs
          # `just bootstrap k8s update-charts` pulls OCI-only charts
          kubernetes-helm
          # `just bootstrap nix install`: nixos-anywhere itself, and an
          # OpenSSL-linked ssh-keygen (Apple's cannot read PKCS#8 host keys)
          nixos-anywhere
          openssh

          # Networking / WireGuard (wg-holonet key gen + diagnostics)
          wireguard-tools

          # Python (homelab CLI + docs via `uv run`)
          python313
          uv
          nodejs
          pnpm

          # Diagrams / docs
          d2
          nixos-render-docs

          # AI tooling
          openspec

          # Misc
          tmux
          fd
          nushell-plugged
          gettext # envsubst — `just bootstrap mikrotik render`
        ];

        env = {
          NIX_SSL_CERT_FILE = "${caBundle}";
          SSL_CERT_FILE = "${caBundle}";
        };

        shellHook = ''
          ${config.pre-commit.installationScript}
        '';
      };
    };
}
