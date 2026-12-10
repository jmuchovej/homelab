{ lib, ... }:
let
  inherit (lib)
    splitString
    removeSuffix
    getExe'
    ;

  argv = splitString " ";

  script-name = script: suffix: removeSuffix suffix (baseNameOf script);

  get-program' = package: name: baseNameOf (getExe' package name);

  get-program = p: get-program' p p.meta.mainProgram;

  mk-nu-script =
    pkgs: path:
    pkgs.writers.writeNuBin "${script-name path ".nu"}" {
      check = pkgs.writeShellScript "nu-check" ''
        ${lib.getExe pkgs.nushell} --no-config-file --commands "if not (nu-check --debug '$1') { exit 1 }"
      '';
    } path;
in
{
  _rbn-lib = {
    inherit
      argv
      get-program
      get-program'
      mk-nu-script
      ;
  };
}
