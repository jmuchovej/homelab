{ rbn-policies, ... }:
{
  rbn.programs._.browsers = {
    macos = _: {
      homebrew.masApps = {
        "Velja" = 1607635845;
      };
    };

    _.arc = {
      dock.key = "Arc";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "arc" {
          macos.homebrew.casks = [ "arc" ];
        })
      ];
    };

    _.brave = {
      dock.key = "Brave Browser";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "brave" {
          hm-linux = _: {
            programs.brave.enable = true;
          };

          macos.homebrew.casks = [ "brave-browser" ];
        })
      ];
    };

    _.firefox = {
      dock.key = "Firefox Developer Edition";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "firefox" {
          hm-linux = { pkgs, ... }: {
            programs.firefox.package = pkgs.firefox-devedition;
          };

          hm-macos = {
            # Installed via Brew's `firefox@developer-edition`
            programs.firefox.package = null;
          };

          macos.homebrew.casks = [ "firefox@developer-edition" ];

          hm = { config, user, ... }: {
            programs.firefox = {
              enable = true;

              profiles = {
                "dev-edition-default" = {
                  id = 0;
                  path = user.name;
                };

                ${user.name} = {
                  inherit (import ./_browsers/firefox-profile.nix { inherit config; })
                    extensions
                    search
                    settings
                    ;
                  id = 1;
                };
              };
            };
          };
        })
      ];
    };

    _.google-chrome = {
      dock.key = "Google Chrome";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "google-chrome" {
          hm-linux = _: {
            programs.google-chrome.enable = true;
          };

          macos.homebrew.casks = [ "google-chrome" ];
        })
      ];
    };

    _.vivaldi = {
      dock.key = "Vivaldi";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "vivaldi" {
          hm-linux = _: {
            programs.vivaldi.enable = true;
          };

          macos.homebrew.casks = [ "vivaldi" ];
        })
      ];
    };

    _.zen = {
      dock.key = "Zen";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "zen" {
          hm-linux = { pkgs, ... }: {
            home.packages = [ pkgs.zen-browser ];
          };

          # macos.homebrew.casks = [ "zen-browser" ];
        })
      ];
    };
  };
}
