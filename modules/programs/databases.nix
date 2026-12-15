{ rbn-policies, ... }:
{
  rbn.programs._.databases = {
    _.beekeeper.includes = [
      (rbn-policies.when-desktop "beekeeper" {
        hm = { pkgs, ... }: {
          home.packages = [ pkgs.beekeeper-studio ];
        };
      })
    ];

    _.dbeaver.includes = [
      (rbn-policies.when-desktop "dbeaver" {
        hm = { pkgs, ... }: {
          home.packages = [ pkgs.dbeaver-bin ];
        };
      })
    ];
  };
}
