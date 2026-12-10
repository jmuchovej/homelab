## Codex: OpenAI's terminal coding agent. Only the CLI is managed here — there
## is no Codex desktop app to pair with, unlike Claude and Gemini.
##
## `programs.codex` looks superficially like `programs.antigravity-cli` but
## shares almost none of its schema: `settings` is Codex's `config.toml`
## (<https://developers.openai.com/codex/config-reference>), `context` is a bare
## path rather than an attrset of named files, and there is no `defaultModel`.
{ __findFile, ... }: {
  rbn.programs._.ai-tools._.codex = {
    includes = [ <rbn/programs/ai-tools/codex/cli> ];

    _.cli = {
      includes = [
        <rbn/programs/ai-tools/skills>
        <rbn/programs/ai-tools/codegraph>
      ];

      hm = { config, pkgs, ... }: {
        programs.codex = {
          enable = true;
          package = pkgs.llm-agents.codex;
          context = ./_system-prompt.md;
          settings.shell_environment_policy.set = config.rbn.ai-tools.env;
        };
      };
    };

    _.desktop = {
      dock.key = "ChatGPT";
      dock.source = "hm";

      includes = [
        <rbn/programs/ai-tools/skills>
        <rbn/programs/ai-tools/codegraph>
      ];

      hm = { pkgs, ... }: {
        home.packages = [ pkgs.llm-agents.chatgpt ];
      };
    };
  };
}
