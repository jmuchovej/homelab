## Deterministic identity for libvirt objects, so a domain keeps its UUID and
## MAC across rebuilds without any stored state.
##
##   mk-uuid   — md5 of a seed string, shaped 8-4-4-4-12
##   mk-vm-mac — `52:54:00:` (qemu's locally administered prefix) + the first
##               six hex digits of md5 of the name
_:
let
  md5 = builtins.hashString "md5";
in
{
  _rbn-lib = {
    mk-uuid =
      seed:
      let
        sub = start: len: builtins.substring start len (md5 seed);
      in
      "${sub 0 8}-${sub 8 4}-${sub 12 4}-${sub 16 4}-${sub 20 12}";

    mk-vm-mac =
      name:
      let
        octet = i: builtins.substring (i * 2) 2 (md5 name);
      in
      "52:54:00:${octet 0}:${octet 1}:${octet 2}";
  };
}
