{
  rbn.programs._.terminal._.direnv.hm = { pkgs, ... }: {
    programs.direnv = {
      enable = true;
      package = pkgs.direnv;
      nix-direnv.enable = true;
    };

    rbn.ai-tools.env.DIRENV_LOG_FORMAT = "";

    programs.git.ignores = [
      ".direnv/"
      ".envrc.local"
      "!.envrc"
    ];
  };
}
