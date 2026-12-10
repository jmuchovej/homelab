{ inputs, ... }: {
  flake-file.inputs.nixvirt.url = "github:AshleyYakeley/NixVirt";

  rbn.system._.virtualization = {
    imports = [ inputs.nixvirt.nixosModules.default ];

    nixos = _: {
      virtualisation.libvirtd.enable = true;
    };

    _.apptainer.nixos = { pkgs, ... }: {
      programs.singularity = {
        enable = true;
        package = pkgs.apptainer;
      };
    };

    _.apptainer._.nvidia.nixos = {
      hardware.nvidia-container-toolkit.enable = true;
    };

    _.operator.nixos = { user, ... }: {
      users.users.${user.userName}.extraGroups = [
        "libvirtd"
        "kvm"
      ];
    };
  };
}
