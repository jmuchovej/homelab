{
  rbn.shells._.zsh = {
    os = { pkgs, ... }: {
      environment.shells = [ pkgs.zsh ];
    };

    hm-linux = _: {
      programs.zsh.envExtra = ''
        # setopt no_global_rcs
      '';
    };

    hm = { config, ... }: {
      home.shell.enableZshIntegration = true;

      programs.zsh = {
        enable = true;

        # zprof.enable = true;

        autocd = true;
        enableCompletion = true;

        dotDir = "${config.xdg.configHome}/zsh";

        initContent = ''
          setopt autocd               #: cd by typing dir name, if it\'s not a cmd
          setopt autolist             #: auto-list choices on ambiguous completion
          setopt automenu             #: auto use menu completion
          setopt always_to_end        #: move cursor to end if word as one match
          setopt hist_ignore_all_dups #: remove older duplicate entries from hist
          setopt hist_reduce_blanks   #: remove blanks from hist
          setopt inc_append_history   #: save hist entries as soon as they're entered
          setopt share_history        #: share hist between diff instances
          setopt correct_all          #: autocorrect cmds
          setopt interactive_comments #: allow commends in interactive shells
          setopt completeinword

          bindkey "[D" backward-word
          bindkey "[C" forward-word

          bindkey "^[a" beginning-of-line
          bindkey "^[e" end-of-line

          bindkey '^[[3~' delete-char
          bindkey '^[3;5~' delete-char

          bindkey "$terminfo[kcuu1]" history-substring-search-up
          bindkey "$terminfo[kcud1]" history-substring-search-down
          bindkey -M vicmd 'k' history-substring-search-up
          bindkey -M vicmd 'j' history-substring-search-down

          HISTORY_SUBSTRING_SEARCH_ENSURE_UNIQUE=1
        '';

        history = {
          share = true;
          path = "${config.xdg.dataHome}/zsh/zsh_history";
          extended = true;
          save = 100000;
          size = 100000;
          expireDuplicatesFirst = true;
          ignoreDups = true;
          ignoreSpace = true;
        };

        sessionVariables = {
          LC_ALL = "en_US.UTF-8";
        };

        antidote = {
          enable = true;
          useFriendlyNames = true;
          plugins = [
            "romkatv/zsh-defer"
            "zdharma-continuum/fast-syntax-highlighting kind:defer"
            "zsh-users/zsh-completions kind:defer"
            "zsh-users/zsh-autosuggestions kind:defer"
            "ohmyzsh/ohmyzsh path:history-substring-search kind:defer"
            "hlissner/zsh-autopair"
            "getantidote/use-omz"
            "ohmyzsh/ohmyzsh path:plugins/git"
            "ohmyzsh/ohmyzsh path:plugins/jj"
            "ohmyzsh/ohmyzsh path:plugins/fzf"
            "ohmyzsh/ohmyzsh path:plugins/gh"
            "ohmyzsh/ohmyzsh path:plugins/gitignore"
            "ohmyzsh/ohmyzsh path:plugins/lol"
          ];
        };
      };
    };
  };
}
