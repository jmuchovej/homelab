{ inputs, ... }: {
  perSystem =
    { pkgs, lib, ... }:
    let
      # treefmt-nix used to generate these two; the toml names them by these names.
      treefmt-just = pkgs.writeShellApplication {
        name = "treefmt-just";
        runtimeInputs = [ pkgs.just ];
        text = ''
          set -eu

          for file in "$@"; do
            just --fmt --unstable --justfile "$file"
          done
        '';
      };
      treefmt-statix = pkgs.writeShellApplication {
        name = "treefmt-statix";
        runtimeInputs = [ pkgs.statix ];
        text = ''
          set -eu

          for file in "$@"; do
            statix fix --config "${inputs.self}/.config/statix.toml" "$file"
          done
        '';
      };

      formatters = with pkgs; [
        # keep-sorted start
        deadnix
        groovy
        keep-sorted
        nixf-diagnose
        nixfmt-rs
        npm-groovy-lint
        opentofu
        oxfmt
        oxipng
        ruff
        shfmt
        tombi
        treefmt-just
        treefmt-statix
        typos
        # keep-sorted end
      ];

      treefmt = pkgs.treefmt.withConfig {
        runtimeInputs = formatters;
        configFile = "${inputs.self}/.config/treefmt.toml";
      };

      sandboxed-removals = with pkgs; [
        # `npm-groovy-lint` runs a local JVM server which can't spawn in the build
        # sandbox, so we need to omit it and skip the groovy formatter
        npm-groovy-lint
        groovy
      ];
      treefmt-sandboxed = pkgs.treefmt.withConfig {
        runtimeInputs = lib.subtractLists sandboxed-removals treefmt.runtimeInputs;
        settings = (lib.importTOML treefmt.config.configFile) // {
          allow-missing-formatter = true;
        };
      };
    in
    {
      formatter = treefmt;
      checks.treefmt = treefmt-sandboxed.check inputs.self;

      # Consumed by devShells.default via inputsFrom: the formatters stay on PATH
      # for editors, and `treefmt` is the wrapper above.
      devShells.formatting = pkgs.mkShell {
        packages = [ treefmt ];
      };
    };
}
