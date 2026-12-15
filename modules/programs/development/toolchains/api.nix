{ den, rbn-policies, ... }:
{
  rbn.programs._.development._.toolchains._.api = {
    _.bruno = {
      dock.key = "Bruno";
      dock.source = "hm";

      includes = [
        (rbn-policies.when-desktop "bruno" {
          hm = { pkgs, ... }: {
            home.packages = [ pkgs.bruno ];
          };
        })
      ];
    };

    _.postman.includes = [
      (rbn-policies.when-desktop "postman" {
        includes = [ (den.batteries.unfree [ "postman" ]) ];

        hm = { pkgs, ... }: {
          home.packages = [ pkgs.postman ];
        };
      })
    ];
  };
}
