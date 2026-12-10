{
  __findFile,
  inputs,
  lib,
  ...
}:
let
  ai-tools-lib = import ./_lib.nix {
    inherit lib;
    inherit (inputs) import-tree;
    hooks-dir = ./hooks;
  };

  # Local skills: each `skills/<name>/SKILL.md` is one skill.
  local-skills = ai-tools-lib.load-skills ./skills;

  # Upstream Anthropic skills (subset; rev pinned via the flake input).
  anthropic-skills = ai-tools-lib.pluck-skills inputs.anthropic-skills [
    "docx"
    "frontend-design"
    "mcp-builder"
    "pdf"
    "pptx"
    "skill-creator"
    "webapp-testing"
    "xlsx"
  ];
  # Upstream `marimo` skills (subset; rev pinned via the flake input).
  marimo-skills = ai-tools-lib.pluck-skills inputs.marimo-skills [
    "auto-paper-demo"
    "implement-paper-auto"
    "implement-paper"
    "jupyter-to-marimo"
    "marimo-batch"
    "marimo-notebook"
    "streamlit-to-marimo"
  ];
  upstream-skills = anthropic-skills // marimo-skills;

  skills = local-skills // upstream-skills;
  skills-tree = ".agents/skills";
in
{
  flake-file.inputs = {
    llm-agents.url = "github:numtide/llm-agents.nix";
    anthropic-skills = {
      flake = false;
      url = "github:anthropics/skills/1ed29a03dc852d30fa6ef2ca53a67dc2c2c2c563";
    };
    marimo-skills = {
      flake = false;
      url = "github:marimo-team/skills/6454470960d3cd57151aaeffb1176dd55f598b18";
    };
    mcp-servers.url = "github:natsukium/mcp-servers-nix";
  };

  flake.overlays.llm-agents = inputs.llm-agents.overlays.shared-nixpkgs;

  den.default = {
    hm = {
      imports = [ inputs.mcp-servers.homeManagerModules.default ];
    };

    # Native `homeManager`: the forwarded `hm` class cannot carry `options`.
    homeManager =
      {
        config,
        lib,
        pkgs,
        ...
      }:
      let
        inherit (lib) mkOption types;
        conditional-mcp = pkgs.writers.writeNuBin "conditional-mcp" {
          check = pkgs.writeShellScript "nu-check" ''
            ${lib.getExe pkgs.nushell} --no-config-file --commands "if not (nu-check --debug '$1') { exit 1 }"
          '';
        } (builtins.readFile ./conditional-mcp.nu);
      in
      {
        options.rbn.mcp-servers.conditional-servers = mkOption {
          default = { };
          description = "stdio MCP servers started only in trees where a marker exists in the cwd or an ancestor, or `probe` holds.";
          type = types.attrsOf (
            types.submodule {
              options = {
                markers = mkOption {
                  type = types.listOf types.str;
                  default = [ ];
                };
                probe = mkOption {
                  type = types.nullOr types.str;
                  default = null;
                  description = "nushell expression run in the cwd; the server starts when it evaluates to `true`.";
                };
                command = mkOption { type = types.str; };
                args = mkOption {
                  type = types.listOf types.str;
                  default = [ ];
                };
                env = mkOption {
                  type = types.attrsOf types.str;
                  default = { };
                };
              };
            }
          );
        };

        options.rbn.ai-tools.env = mkOption {
          type = types.attrsOf types.str;
          default = { };
          description = "Environment for every agent harness's shell tool; each harness aspect renders it into its own mechanism.";
        };

        config.mcp-servers.settings.servers = lib.mapAttrs (
          _: server:
          {
            type = "stdio";
            command = lib.getExe conditional-mcp;
            args = [
              (builtins.toJSON { inherit (server) markers probe; })
              server.command
            ]
            ++ server.args;
          }
          // lib.optionalAttrs (server.env != { }) { inherit (server) env; }
        ) config.rbn.mcp-servers.conditional-servers;
      };
  };

  rbn.programs._.ai-tools = {
    includes = [
      <rbn/programs/ai-tools/paseo>
    ];

    hm = { pkgs, ... }: {
      home.packages = with pkgs.llm-agents; [
        entire
        agent-browser
        rtk
      ];
    };
  };

  rbn.programs._.ai-tools._.mcp = {
    hm = _: {
      programs.mcp.enable = true;

      # keep-sorted start
      programs.antigravity-cli.enableMcpIntegration = true;
      programs.claude-code.enableMcpIntegration = true;
      programs.codex.enableMcpIntegration = true;
      programs.github-copilot-cli.enableMcpIntegration = true;
      programs.opencode.enableMcpIntegration = true;
      # keep-sorted end
    };
  };

  rbn.programs._.ai-tools._.skills = {
    hm = { pkgs, lib, ... }: {
      home.file = lib.mapAttrs' (
        name: path: lib.nameValuePair "${skills-tree}/${name}" { source = path; }
      ) skills;

      # keep-sorted start
      programs.antigravity-cli.skills = skills;
      programs.claude-code.skills = skills;
      programs.codex.skills = skills;
      programs.github-copilot-cli.skills = skills;
      programs.opencode.skills = skills;
      # keep-sorted end

      home.packages = with pkgs.llm-agents; [
        funes
        openspec
        openspecui
      ];
    };
  };
}
