{
  inputs,
  lib,
  __findFile,
  ...
}:
let
  virt = (import ../../_lib/virt.nix { })._rbn-lib;
in
{
  flake-file.inputs.nixvirt.url = "github:AshleyYakeley/NixVirt";

  den.schema.host =
    { lib, ... }:
    let
      inherit (lib) mkOption;
      inherit (lib.types) nullOr str;
    in
    {
      options.virtualization = {
        uplink = mkOption {
          type = nullOr str;
          default = null;
          example = "enp7s0";
          description = ''
            The hypervisor's physical uplink. Guest VLANs ride tagged
            sub-interfaces of it; the uplink's own configuration is never
            touched. Required once the host declares any guest.
          '';
        };

        images-dataset = mkOption {
          type = str;
          default = "warp/vms";
          description = ''
            ZFS dataset under which each guest gets a dataset of its own,
            holding its disk and config drive.
          '';
        };
      };
    };

  rbn.system._.virtualization._.libvirt = {
    includes = [ <rbn/system/virtualization/operator> ];

    nixos =
      { pkgs, ... }:
      {
        imports = [ inputs.nixvirt.nixosModules.default ];

        virtualisation.libvirt.enable = true;

        # The daemon, not `virtualisation.libvirt.package`: NixVirt builds its
        # helper's Python bindings from its own pinned nixpkgs, and those fail
        # to build against a newer libvirt than that channel's.
        virtualisation.libvirtd.package = pkgs.libvirt;
        virtualisation.libvirtd.qemu.runAsRoot = false;
        # each guest aspect starts its own guests; libvirt-guests only stops them
        virtualisation.libvirtd.onBoot = "ignore";
        virtualisation.libvirtd.onShutdown = "shutdown";

        environment.systemPackages = with pkgs; [
          virt-manager
          qemu-utils
        ];
      };
  };

  flake.tests.system.virtualization = {
    test-identity-is-pinned = {
      expr = {
        uuid = virt.mk-uuid "domain-talos-waypoints-so";
        mac = virt.mk-vm-mac "talos-waypoints-so";
      };
      expected = {
        uuid = "f200d0f5-1605-00ee-d275-b57c204e40eb";
        mac = "52:54:00:e8:de:79";
      };
    };

    test-mac-is-locally-administered-unicast = {
      expr =
        let
          first = builtins.substring 0 2 (virt.mk-vm-mac "talos-waypoints-so");
          bit = n: lib.mod (lib.fromHexString first / n) 2;
        in
        {
          local = bit 2;
          multicast = bit 1;
        };
      expected = {
        local = 1;
        multicast = 0;
      };
    };

    test-clusters-never-collide = {
      expr =
        let
          a = "talos-waypoints-so";
          b = "talos-fare-fyi";
        in
        {
          uuid = virt.mk-uuid "domain-${a}" == virt.mk-uuid "domain-${b}";
          mac = virt.mk-vm-mac a == virt.mk-vm-mac b;
        };
      expected = {
        uuid = false;
        mac = false;
      };
    };
  };
}
