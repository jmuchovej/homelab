{ den, ... }: {
  rbn.programs._.gaming = {
    includes = [
      (den.batteries.unfree [ "steam" ])
      (den.batteries.unfree [ "gogg" ])
    ];
    hm-linux = { pkgs, ... }: {
      home.packages = with pkgs; [
        steam
        gogg
      ];
    };

    macos = _: {
      homebrew.casks = [ "steam" ];
    };
  };
}
