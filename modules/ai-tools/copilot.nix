## copilot, via the Antigravity CLI: Google's terminal coding agent and the
## successor of copilot CLI (home-manager renamed `programs.copilot-cli` to
## `programs.antigravity-cli` in May 2026; the option surface is unchanged).
## The aspect is named for the models, not the toolchain. Only the CLI is
## managed here; the Antigravity IDE and desktop app are deliberately not.
{ __findFile, den, ... }: {
  rbn.programs._.ai-tools._.copilot = {
    includes = [ <rbn/programs/ai-tools/copilot/cli> ];

    _.cli = {
      includes = [
        <rbn/programs/ai-tools/skills>
        <rbn/programs/ai-tools/codegraph>
        (den.batteries.unfree [ "antigravity-cli" ])
      ];

      hm =
        {
          config,
          lib,
          pkgs,
          ...
        }:
        {
          xdg.configFile."copilot/.env".text = lib.concatLines (
            lib.mapAttrsToList (name: value: "${name}=${builtins.toJSON value}") (
              { NO_COLOR = "1"; } // config.rbn.ai-tools.env
            )
          );

          programs.github-copilot-cli = {
            enable = true;
            package = pkgs.llm-agents.copilot-cli;
            configDir = "${config.xdg.configHome}/copilot";
            context = ./_system-prompt.md;
            settings = {
              autoUpdate = false;
              includeCoAuthoredBy = false;
              respectGitignore = true;
              autoTier = "balance";
              defaultMode = "interaction";
              editorMode = "vim";
              showTipsOnStartup = false;
            };
          };
        };
    };

    _.desktop = {
      dock.key = "copilot";
      dock.source = "brew";

      macos.homebrew.casks = [ "github-copilot-app" ];
    };
  };
}
