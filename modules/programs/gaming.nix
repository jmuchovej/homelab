{
  __findFile,
  den,
  rbn-policies,
  ...
}:
{
  rbn.programs._.gaming = {
    includes = [
      <rbn/programs/gaming/steam>
      <rbn/programs/gaming/gog-galaxy>
    ];

    _.steam = _: {
      includes = [
        (rbn-policies.when-desktop "steam" {
          includes = [ (den.batteries.unfree [ "steam" ]) ];
          hm-linux = { pkgs, ... }: {
            home.packages = [ pkgs.steam ];
          };
          macos.homebrew.casks = [ "steam" ];
        })
      ];
    };

    _.gog-galaxy = _: {
      includes = [
        (rbn-policies.when-desktop "gog-galaxy" {
          includes = [ (den.batteries.unfree [ "gogg" ]) ];

          hm-linux = { pkgs, ... }: {
            home.packages = [ pkgs.gogg ];
          };
          macos.homebrew.casks = [ "gog-galaxy" ];
        })
      ];
    };
  };
}
