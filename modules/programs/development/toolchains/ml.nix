{ __findFile, ... }: {
  rbn.programs._.development._.toolchains._.ml = {
    hm = { pkgs, ... }: {
      home.packages = [ pkgs.huggingface-cli ];
    };
  };
}
