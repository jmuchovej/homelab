{ rbn-policies, ... }: {
  rbn.programs._.media = {
    _.ferium = {
      hm = { pkgs, ... }: {
        home.packages = [ pkgs.ferium ];
      };
    };

    _.plex = {
      # TODO: needs upstream nixpkg support for plex-desktop and plexamp
      hm = _: { };

      macos.homebrew.casks = [
        "plex"
        "plexamp"
      ];
    };

    _.spotify = {
      dock.key = "Spotify";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "spotify" {
          hm-macos = { pkgs, ... }: {
            home.packages = [ pkgs.rbn.no-tunes ];

            launchd.agents.no-tunes = {
              enable = true;
              config = {
                ProgramArguments = [
                  "${pkgs.rbn.no-tunes}/Applications/noTunes.app/Contents/MacOS/noTunes"
                ];
                RunAtLoad = true;
                ProcessType = "Interactive";
              };
            };

            targets.darwin.defaults."digital.twisted.noTunes" = {
              replacement = "~/Applications/Spotify.app";
              hideIcon = 1;
            };
          };

          macos = _: {
            homebrew.casks = [ "spotify" ];
          };
        })
      ];
    };
  };
}
