{ __findFile, den, ... }: {
  rbn.programs._.development._.languages._.julia = {
    includes = [
      <rbn/programs/development/data/toml>
      (den.provides.insecure [
        "julia-bin-1.10.14"
        "julia-bin-1.10.12"
        "julia-bin-1.11.9"
      ])
    ];

    hm =
      {
        lib,
        pkgs,
        config,
        ...
      }:
      let
        inherit (lib)
          replaceString
          mapAttrsToList
          mapAttrs
          concatStringsSep
          ;

        tools = [
          "AbbreviatedStackTraces"
          "BenchmarkTools"
          "OhMyREPL"
          "Revise"
        ];

        tool-envs = mapAttrs (_: jl: (jl.withPackages tools).projectAndDepot) {
          "1.10" = pkgs.julia_110-bin;
          "1.11" = pkgs.julia_111-bin;
          "1.12" = pkgs.julia_112-bin;
          # "1.13" = pkgs.julia_113-bin;
        };

        julia-lsp = lib.rbn.mk-lsp {
          # TODO(jmuchovej): SymbolServer 8.0.1 currently fails on Julia 1.13 (@2026-11-21)
          pkg = pkgs.julia_112-bin.withPackages [
            "LanguageServer"
            "SymbolServer"
          ];
          extensions.".jl" = "julia";
          # `symserver_store_path` must be writable: SymbolServer's default is a
          # `store/` dir inside its own package, which under nix is the read-only
          # depot in /nix/store (mkdir EACCES on first index, server exits).
          args = [
            "-e"
            ''using LanguageServer, SymbolServer; runserver(stdin, stdout, LanguageServer.choose_env(), nothing, joinpath(homedir(), ".julia", "symbolstorev5"))''
          ];
        };

        # JETLS is not in the General registry, so `withPackages` can't build it:
        # activation installs it as a Pkg app at a pinned dated tag instead.
        # Keep `jetls-rev` in step with the Zed extension's pin (JETLS_REVISION).
        jetls-rev = "2026-12-16";
        jetls-julia = pkgs.julia_112-bin; # JETLS needs Julia >= 1.12.2
        jetls-bin = "${config.home.homeDirectory}/.julia/bin/jetls";
        jetls-stamp = "${config.xdg.stateHome}/jetls/install-stamp";

        to-dict = ver: env: ''${"    "}v"${ver}" => "${env}",'';
        tool-table = concatStringsSep "\n" (mapAttrsToList to-dict tool-envs);
        startup-jl = builtins.readFile ./startup.jl;
      in
      {
        home.packages = [ pkgs.julia-bin ];
        home.file.".julia/config/startup.jl".text = replaceString "# @@tool-envs@@" tool-table startup-jl;
        home.sessionVariables.JULIA_PKG_USE_CLI_GIT = "true";

        programs.vscode = {
          profiles.default.extensions = with pkgs.open-vsx; [
            julialang.language-julia
          ];
          profiles.default.userSettings = {
            "julia.symbolCacheDownload" = true;
            "terminal.integrated.commandsToSkipShell" = [
              "language-julia.interrupt"
            ];
          };
        };

        # https://zed.dev/docs/languages/julia
        # https://github.com/JuliaEditorSupport/zed-julia
        programs.zed-editor = {
          extensions = [ "julia" ];
          extraPackages = [ julia-lsp.pkg ];
          userSettings = {
            languages.Julia = {
              tab_size = 4;
              formatter = "language_server";
            };
          };
        };

        # Reinstalls only when the pin or the Julia build changes. A failure warns
        # instead of failing the switch and writes no stamp, so the next switch retries.
        # `GIT_CONFIG_GLOBAL=/dev/null` drops the global `insteadOf` rules, so the
        # clone is anonymous https and needs no ssh agent during activation.
        home.activation.jetls = lib.hm.dag.entryAfter [ "writeBoundary" ] ''
          want="${jetls-rev} ${jetls-julia}"
          if [[ ! -x "${jetls-bin}" || "$(cat "${jetls-stamp}" 2>/dev/null)" != "$want" ]]; then
            if run env JULIA_PKG_USE_CLI_GIT=true GIT_CONFIG_GLOBAL=/dev/null \
                PATH="${pkgs.git}/bin:$PATH" \
                ${jetls-julia}/bin/julia --startup-file=no --history-file=no \
                -e 'using Pkg; Pkg.Apps.add(url="https://github.com/aviatesk/JETLS.jl", rev="${jetls-rev}")'; then
              run mkdir -p "$(dirname "${jetls-stamp}")"
              [[ -v DRY_RUN ]] || echo "$want" > "${jetls-stamp}"
            else
              warnEcho "JETLS ${jetls-rev} failed to install; the next switch retries."
            fi
          fi
        '';

        programs.claude-code.lspServers = {
          julia = {
            command = jetls-bin;
            args = [ "serve" ];
            extensionToLanguage.".jl" = "julia";
          };
        };
      };
  };
}
