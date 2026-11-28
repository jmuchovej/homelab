{
  rbn.programs._.terminal._.mise.hm = { config, lib, ... }: {
    programs.direnv.mise.enable = false;

    programs.mise = {
      enable = true;
      enableZshIntegration = false;
      enableBashIntegration = false;
      enableFishIntegration = false;
      enableNushellIntegration = false;
      mutableSettings = true;
    };

    rbn.mcp-servers.conditional-servers.mise = {
      probe = ''
        ^${lib.getExe config.programs.mise.package} config ls --json
        | from json
        | get path
        | any {|p| not (($p | str starts-with "${config.xdg.configHome}/mise/") or ($p | str starts-with "/etc/mise/")) }
      '';
      command = lib.getExe config.programs.mise.package;
      args = [ "mcp" ];
      env = {
        MISE_EXPERIMENTAL = "1";
      };
    };
  };
}
