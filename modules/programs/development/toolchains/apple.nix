{ __findFile, ... }: {
  rbn.programs._.development._.toolchains._.apple = {
    includes = [
      <rbn/programs/development/languages/swift>
    ];

    hm-macos = { pkgs, ... }: {
      home.packages = with pkgs; [
        xcodegen
        xcodes
      ];
    };
  };
}
