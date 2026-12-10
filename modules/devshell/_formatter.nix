{
  lib,
  pkgs,
  self,
}:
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
        statix fix --config "${self}/.config/statix.toml" "$file"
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

  settings = lib.importTOML "${self}/.config/treefmt.toml";
  treefmt = pkgs.treefmt.withConfig {
    runtimeInputs = formatters;
    inherit settings;
  };

  sandboxed-removals = with pkgs; [
    # `npm-groovy-lint` runs a local JVM server which can't spawn in the build
    # sandbox, so we need to omit it and skip the groovy formatter
    npm-groovy-lint
    groovy
  ];
  treefmt-sandboxed = pkgs.treefmt.withConfig {
    runtimeInputs = lib.subtractLists sandboxed-removals treefmt.runtimeInputs;
    settings = settings // {
      allow-missing-formatter = true;
    };
  };
in
{
  inherit treefmt;
  check = treefmt-sandboxed.check self;
}
