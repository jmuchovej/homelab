_: {
  rbn.programs._.ai-tools._.codegraph = {
    hm = { lib, pkgs, ... }: {
      home.packages = [ pkgs.llm-agents.codegraph ];

      programs.git.ignores = [
        ".codegraph/"
      ];

      mcp-servers.settings.servers = {
        codegraph = {
          type = "stdio";
          command = lib.rbn.get-program pkgs.llm-agents.codegraph;
          args = lib.rbn.argv "server --mcp";
        };
      };
    };
  };
}
