{
  rbn.programs._.terminal._.direnv.hm = { pkgs, ... }: {
    programs.direnv = {
      enable = true;
      package = pkgs.direnv;
      nix-direnv.enable = true;
      # * to silence info logs, particularly for agents
      stdlib = ''
        if [[ -v DIRENV_LOG_FORMAT && -z $DIRENV_LOG_FORMAT ]] && declare -F _nix_direnv_warning >/dev/null; then
          _nix_direnv_warning() { log_error "''${_NIX_DIRENV_LOG_PREFIX-nix-direnv: }$*"; }
        fi
      '';
    };

    rbn.ai-tools.env.DIRENV_LOG_FORMAT = "";

    programs.git.ignores = [
      ".direnv/"
      ".envrc.local"
      "!.envrc"
    ];
  };
}
