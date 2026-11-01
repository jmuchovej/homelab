{
  rbn.programs._.terminal._.topgrade.hm = { config, ... }: {
    programs.topgrade = {
      enable = true;

      settings = {
        misc = {
          no_retry = true;
          display_time = true;
          notify_end = "never";
          only = [
            "system"
            "git_repos"
          ];
          no_self_update = true;
          last = [ "system" ];
          show_skipped = true;
          run_in_tmux = true;
        };
        linux = {
          nix_arguments = "--flake";
          nix_env_arguments = "--prebuilt-only";
          home_manager_arguments = [
            "--flake"
            "file"
          ];
        };
        git = {
          repos = [
            "${config.home.sessionVariables.SRC_TREE}/**/"
          ];
          pull_predefined = false;
          fallback_to_fetch_default = true;
        };
      };
    };
  };
}
