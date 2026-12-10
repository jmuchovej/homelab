{ __findFile, ... }: {
  rbn.programs._.development._.toolchains._.ml = {
    hm = { lib, pkgs, ... }: {
      home.packages = [
        pkgs.git-xet
        # hiPrio: so that it wins over `hf`/`tiny-agents` the <rbn/programs/development/langauges/python> exposes via `transformers`.
        (lib.hiPrio pkgs.huggingface-cli)
      ];
    };
  };
}
