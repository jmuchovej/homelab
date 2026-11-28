{ __findFile, ... }:
{
  rbn.programs._.development._.toolchains._.tauri = {
    includes = [
      <rbn/programs/development/languages/rust>
      <rbn/programs/development/languages/typescript>
    ];

    hm = { lib, ... }: {
      rbn.mcp-servers.conditional-servers.tauri = {
        markers = [ "src-tauri/Tauri.toml" ];
        command = "pnpx";
        args = lib.rbn.argv "--silent @hypothesi/tauri-mcp-server";
      };
    };
  };
}
