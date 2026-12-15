{
  __findFile,
  den,
  rbn-policies,
  ...
}:
{
  rbn.programs._.documents = {
    _.anytype = {
      dock.key = "Anytype";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "anytype" {
          includes = [
            (den.batteries.unfree [
              "anytype"
              # "anytype-heart"
            ])
          ];

          hm-linux = { pkgs, ... }: {
            home.packages = [ pkgs.anytype ];
          };

          macos.homebrew.casks = [ "anytype" ];
        })
      ];

      hm = { pkgs, ... }: {
        home.packages = with pkgs; [
          anytype-cli
          # anytype-heart
        ];
      };
    };

    _.appflowy = {
      dock.key = "AppFlowy";
      dock.source = "hm";

      includes = [
        (rbn-policies.when-desktop "appflowy" {
          includes = [ (den.batteries.unfree [ "appflowy" ]) ];

          hm = { pkgs, ... }: {
            home.packages = [ pkgs.appflowy ];
          };
        })
      ];
    };

    _.logseq = {
      dock.key = "Logseq";
      dock.source = "hm";

      includes = [
        (rbn-policies.when-desktop "logseq" {
          includes = [ (den.batteries.insecure [ "electron-39.8.10" ]) ];

          hm = { pkgs, ... }: {
            home.packages = [ pkgs.logseq ];
          };
        })
      ];
    };

    _.notion = {
      dock.key = "Notion";
      dock.source = "hm";

      includes = [
        (rbn-policies.when-desktop "notion" {
          includes = [ (den.batteries.unfree [ "notion-app" ]) ];

          hm-macos = { pkgs, ... }: {
            home.packages = [ pkgs.notion-app ];
          };
        })
        <rbn/programs/documents/notion/calendar>
      ];

      _.calendar = {
        dock.key = "Notion Calendar";
        dock.source = "brew";

        includes = [
          (rbn-policies.when-desktop "notion-calendar" {
            macos = _: {
              homebrew.casks = [ "notion-calendar" ];
            };
          })
        ];
      };
    };

    _.obsidian = {
      dock.key = "Obsidian";
      dock.source = "hm";

      includes = [
        (rbn-policies.when-desktop "obsidian" {
          includes = [ (den.batteries.unfree [ "obsidian" ]) ];

          hm = { pkgs, ... }: {
            home.packages = [ pkgs.obsidian ];
          };
        })
      ];
    };

    _.pdfelement = {
      dock.key = "PDFelement";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "pdfelement" {
          macos = _: {
            homebrew.casks = [ "pdfelement" ];
          };
        })
      ];
    };

    _.pdfexpert = {
      dock.key = "PDF Expert";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "pdfexpert" {
          macos = _: {
            homebrew.casks = [ "pdfexpert" ];
          };
        })
      ];
    };
  };

  rbn.programs._.documents._.waypoints = {
    dock.key = "Waypoints";
    dock.source = "hm";

    includes = [
      (rbn-policies.when-desktop "waypoints" {
        hm = { pkgs, ... }: {
          nix.settings = {
            extra-substituters = [ "https://waypoints.cachix.org" ];
            extra-trusted-public-keys = [
              "waypoints.cachix.org-1:LzQKQwec0QZBJzLOVhO3j5oYBZbbzrHjuQYIOQLHZ8U="
            ];
          };

          # TODO: waypoints not in nixpkgs yet
          # home.packages = [ pkgs.waypoints ];
        };
      })
    ];
  };
}
