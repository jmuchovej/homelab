{ den, rbn-policies, ... }: {
  rbn.programs._.social = {
    _.beeper = {
      dock.key = "Beeper Desktop";
      dock.source = "hm";

      includes = [
        (rbn-policies.when-desktop "beeper" {
          includes = [ (den.batteries.unfree [ "beeper" ]) ];

          hm = { pkgs, ... }: {
            home.packages = [ pkgs.beeper ];
          };
        })
      ];

      hm = { pkgs, ... }: {
        home.packages = [ pkgs.beeper-bridge-manager ];
      };
    };

    _.zoom = {
      dock.key = "zoom.us";
      dock.source = "hm";

      includes = [
        (rbn-policies.when-desktop "zoom" {
          includes = [ (den.batteries.unfree [ "zoom" ]) ];

          hm = { pkgs, ... }: {
            home.packages = [ pkgs.zoom-us ];
          };
        })
      ];
    };

    _.zulip = {
      dock.key = "Zulip";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "zulip" {
          hm-linux = { pkgs, ... }: {
            home.packages = [ pkgs.zulip ];
          };

          macos = _: {
            homebrew.casks = [ "zulip" ];
          };
        })
      ];
    };
  };
}
