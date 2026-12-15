{ __findFile, rbn-policies, ... }: {
  rbn.programs._.editors = {
    _.zed = {
      includes = [
        <rbn/programs/editors/zed-editor>
        <rbn/programs/editors/zed-delta>
      ];
    };

    _.zed-editor =
      let
        ui_font_family = "Brandon Text";
        buffer_font_family = "Monaspace Neon NF";
        terminal_font_family = "Monaspace Krypton NF";

        # https://github.com/microsoft/vscode/issues/84018#issuecomment-550176878
        # ! Retrieved from: https://monaspace.githubnext.com/#code-ligatures
        monaspace-liguage-map = {
          calt = true;
          ss01 = true;
          ss02 = true;
          ss03 = true;
          ss04 = true;
          ss05 = true;
          ss06 = true;
          ss07 = true;
          ss08 = true;
          ss09 = true;
          liga = true;
        };
        font-ligature-map = {
          "Monaspace" = monaspace-liguage-map;
          "Monaspace Neon NF" = monaspace-liguage-map;
          "Monaspace Krypton NF" = monaspace-liguage-map;
          "MonaSpice" = monaspace-liguage-map;
          "MonaSpiceNe Nerd Font" = monaspace-liguage-map;
          # ! Painfully determined via: https://www.monolisa.dev/playground
          "MonaLisaNerdFont" = {
            ss04 = true;
            zero = true;
            ss11 = true;
            ss13 = true;
            ss15 = true;
            ss16 = true;
            ss17 = true;
          };
          "JetBrainsMonoNerdFont" = { };
          "FireCodeNerdFont" = { };
          "Brandon Text" = { };
        };

        # the only settings Nix owns: everything else is in ./zed-settings.json.
        font-settings = {
          inherit ui_font_family buffer_font_family;
          ui_font_size = 16;
          ui_font_weight = 500;
          ui_font_features = font-ligature-map.${ui_font_family};
          ui_font_fallbacks = [ ];

          buffer_font_size = 14;
          buffer_font_weight = 500;
          buffer_font_features = font-ligature-map.${buffer_font_family};
          buffer_font_fallbacks = [ ];

          agent_ui_font_family = ui_font_family;
          agent_ui_font_size = 15;
          agent_buffer_font_family = "Monaspace Krypton NF";
          agent_buffer_font_size = 12;

          git_commit_buffer_font_size = 14;

          terminal.font_family = terminal_font_family;
          terminal.font_fallbacks = [
            "Monaspace Neon NF"
            "JetBrainsMono Nerd Font"
            "Monaspace Argon NF"
            "FiraCode Nerd Font"
            "ZedMono Nerd Font"
          ];
          terminal.font_features = font-ligature-map.${terminal_font_family};
          terminal.font_size = 14;
          terminal.font_weight = 400;
        };
      in
      {
        dock.key = "Zed";
        dock.source = "hm";

        includes = [
          (rbn-policies.when-desktop "zed" {
            # `inputs` is a flake-parts arg, not a home-manager module arg — closing over
            # it from the file scope is the only way in (see `ai-tools/claude.nix`).
            hm = { lib, pkgs, ... }: {
              home.shellAliases.zed = "zeditor";

              programs.zed-editor = {
                enable = true;
                package = pkgs.zed-editor;
                enableMcpIntegration = true;
                # TODO: make this contingent on whether i'm on a server/cluster
                # defaultEditor = true;
                # TODO: make this contingent on whether i'm on a server/cluster
                installRemoteServer = true;
                # Per-language servers, extensions and settings live in
                # `programs/development/{data,languages}`; only editor-generic
                # extensions stay here.
                extensions = [
                  "env"
                  "comment"
                  "pkl"
                ];
                mutableUserSettings = true;
                userSettings = lib.mkMerge [
                  (lib.importJSON ./zed-settings.json)
                  font-settings
                ];
                mutableUserKeymaps = true;
                userKeymaps = lib.importJSON ./zed-keybinds.json;
                mutableUserTasks = true;
                userTasks = lib.importJSON ./zed-tasks.json;
                mutableUserDebug = true;
              };
            };
          })
        ];
      };

    _.zed-delta = {
      dock.key = "Delta";
      dock.source = "brew";

      includes = [
        (rbn-policies.when-desktop "zed-delta" {
          macos = _: {
            homebrew.casks = [ "zed-delta" ];
          };

          hm = _: {
            programs.git.ignores = [
              ".delta/"
            ];
          };
        })
      ];
    };
  };
}
