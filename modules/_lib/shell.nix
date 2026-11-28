{ lib, pkgs, ... }:
let
  argv = lib.splitString " ";

  get-program' = package: name: lib.baseNameOf (lib.getExe' package name);

  get-program = p: get-program' p p.meta.mainProgram;
in
{
  _rbn-lib = {
    inherit argv get-program get-program';
  };
}
