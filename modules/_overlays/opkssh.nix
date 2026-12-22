# DELETE this file (and its line in ../overlays.nix) once nixpkgs carries
# opkssh >= 0.20.0.
_: _final: prev: {
  opkssh = prev.opkssh.overrideAttrs (
    finalAttrs: _: {
      version = "0.20.0";

      src = prev.fetchFromGitHub {
        owner = "openpubkey";
        repo = "opkssh";
        tag = "v${finalAttrs.version}";
        hash = "sha256-omwwWKLu3HwOAvdTmzfQyuHgDiatR9Bvh6u6dP8MmKA=";
      };

      vendorHash = "sha256-EHT04zE9+z2I7CQ3bqIjNfnHOGW9kNJgKT1FkElUxtE=";

      # The agent tests bind a unix socket under the test's temp dir, and the
      # darwin build dir alone pushes that path past macOS's 104-byte limit.
      preCheck = prev.lib.optionalString prev.stdenv.hostPlatform.isDarwin ''
        export TMPDIR="$(mktemp -d /tmp/XXXXXX)"
      '';
    }
  );
}
