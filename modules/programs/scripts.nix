{
  rbn.programs._.scripts.hm =
    {
      user,
      lib,
      pkgs,
      ...
    }:
    let
      inherit (lib.rbn) mk-nu-script argv;
    in
    {
      home.packages = map (mk-nu-script pkgs) [
        ./_scripts/mkport.nu
        ./_scripts/jj-clone.nu
      ];

      programs.jujutsu.settings.aliases = {
        clone = argv "util exec -- jj-clone";
      };

      xdg.configFile."rbn/forges.toml".source =
        (pkgs.formats.toml { }).generate "forges.toml"
          user.forges;
    };
}
