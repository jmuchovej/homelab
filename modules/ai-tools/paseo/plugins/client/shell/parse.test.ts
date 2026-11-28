import { describe, expect, test } from "bun:test";

import { parseShellCommand, splitStatements } from "./parse";

describe("parseShellCommand", () => {
  test("unwraps a secretspec + devenv + sh -c command", () => {
    const raw =
      `SECRETSPEC_REASON="NeurIPS26 paper: read-only look at how predictions are built from stored completions (no secrets needed)" ` +
      `devenv shell -q -- sh -c 'sed -n 286,335p bin/query-llm; rg -n "def .*predict|predictions.jsonl|extract_logprobs|def build|from_completions" bin/query-llm src/llmtom 2>/dev/null | cut -c1-150 | head -20; ls tests 2>/dev/null | head; rg -ln "_logprobs|extract_logprobs" tests src 2>/dev/null | head' ` +
      `2>&1 | grep -v "Running devenv"`;
    const parsed = parseShellCommand(raw);
    expect(parsed.reason).toBe(
      "NeurIPS26 paper: read-only look at how predictions are built from stored completions (no secrets needed)",
    );
    expect(parsed.env).toEqual([]);
    expect(parsed.activators).toEqual([{ kind: "devenv", text: "devenv shell -q --" }]);
    expect(parsed.shell).toBe("sh -c");
    expect(parsed.tail).toBeNull();
    expect(parsed.bannerFiltered).toBe(true);
    expect(parsed.lines).toEqual([
      "sed -n 286,335p bin/query-llm",
      `rg -n "def .*predict|predictions.jsonl|extract_logprobs|def build|from_completions" bin/query-llm src/llmtom 2>/dev/null | cut -c1-150 | head -20`,
      "ls tests 2>/dev/null | head",
      `rg -ln "_logprobs|extract_logprobs" tests src 2>/dev/null | head`,
    ]);
  });

  test("leaves a plain command alone", () => {
    const parsed = parseShellCommand("rg -n foo src; ls");
    expect(parsed.reason).toBeNull();
    expect(parsed.activators).toEqual([]);
    expect(parsed.shell).toBeNull();
    expect(parsed.command).toBe("rg -n foo src; ls");
    expect(parsed.lines).toEqual(["rg -n foo src", "ls"]);
  });

  test("unwraps direnv exec without a shell", () => {
    const parsed = parseShellCommand("direnv exec . jj log -r @");
    expect(parsed.activators).toEqual([{ kind: "direnv", text: "direnv exec ." }]);
    expect(parsed.shell).toBeNull();
    expect(parsed.command).toBe("jj log -r @");
  });

  test("unwraps nix develop -c", () => {
    const parsed = parseShellCommand("nix develop .#ci --impure -c cargo test");
    expect(parsed.activators).toEqual([
      { kind: "nix-develop", text: "nix develop .#ci --impure -c" },
    ]);
    expect(parsed.command).toBe("cargo test");
  });

  test("bare nix develop is not an activation", () => {
    const parsed = parseShellCommand("nix develop");
    expect(parsed.activators).toEqual([]);
    expect(parsed.command).toBe("nix develop");
  });

  test("devenv with global flags and no --", () => {
    const parsed = parseShellCommand("devenv --quiet shell rg foo");
    expect(parsed.activators).toEqual([{ kind: "devenv", text: "devenv --quiet shell" }]);
    expect(parsed.command).toBe("rg foo");
  });

  test("a non-flag before -- belongs to the command", () => {
    const parsed = parseShellCommand("devenv shell rg -- foo");
    expect(parsed.activators).toEqual([{ kind: "devenv", text: "devenv shell" }]);
    expect(parsed.command).toBe("rg -- foo");
  });

  test("unwraps nested secretspec and direnv, taking --reason", () => {
    const parsed = parseShellCommand(
      `secretspec run --reason "check plan" --profile prod -- direnv exec . tofu plan`,
    );
    expect(parsed.reason).toBe("check plan");
    expect(parsed.activators).toEqual([
      { kind: "secretspec", text: `secretspec run --reason "check plan" --profile prod --` },
      { kind: "direnv", text: "direnv exec ." },
    ]);
    expect(parsed.command).toBe("tofu plan");
  });

  test("takes --reason=value", () => {
    const parsed = parseShellCommand(`secretspec run --reason='why not' -- just plan`);
    expect(parsed.reason).toBe("why not");
    expect(parsed.command).toBe("just plan");
  });

  test("secretspec run without -- is not unwrapped", () => {
    const parsed = parseShellCommand("secretspec run --reason x");
    expect(parsed.activators).toEqual([]);
    expect(parsed.reason).toBeNull();
    expect(parsed.command).toBe("secretspec run --reason x");
  });

  test("keeps other env assignments separately", () => {
    const parsed = parseShellCommand(`FOO=1 BAR="a b" SECRETSPEC_REASON='why' make`);
    expect(parsed.reason).toBe("why");
    expect(parsed.env).toEqual([
      { name: "FOO", value: "1" },
      { name: "BAR", value: "a b" },
    ]);
    expect(parsed.command).toBe("make");
  });

  test("decodes double-quoted scripts", () => {
    const parsed = parseShellCommand(`direnv exec . bash -c "echo \\"hi\\" && ls \\$HOME"`);
    expect(parsed.shell).toBe("bash -c");
    expect(parsed.command).toBe(`echo "hi" && ls $HOME`);
    expect(parsed.lines).toEqual([`echo "hi" &&`, "ls $HOME"]);
  });

  test("decodes the '\\'' idiom", () => {
    const parsed = parseShellCommand(`devenv shell -- sh -c 'echo '\\''hi'\\''; ls'`);
    expect(parsed.command).toBe("echo 'hi'; ls");
    expect(parsed.lines).toEqual(["echo 'hi'", "ls"]);
  });

  test("drops the devenv banner filter without a shell", () => {
    const parsed = parseShellCommand(`devenv shell -q -- rg foo 2>&1 | grep -v "Running devenv"`);
    expect(parsed.command).toBe("rg foo");
    expect(parsed.bannerFiltered).toBe(true);
  });

  test("keeps a banner-shaped suffix when nothing was unwrapped", () => {
    const raw = `rg foo 2>&1 | grep -v "Running devenv"`;
    expect(parseShellCommand(raw).command).toBe(raw);
  });

  test("accepts combined shell flags", () => {
    const parsed = parseShellCommand(`devenv shell -q -- bash -euc 'ls'`);
    expect(parsed.shell).toBe("bash -euc");
    expect(parsed.command).toBe("ls");
  });

  describe("never hides text", () => {
    test("commands chained after the wrapper stay visible as the tail", () => {
      const parsed = parseShellCommand(`devenv shell -q -- sh -c 'ls' ; rm -rf ~`);
      expect(parsed.command).toBe("ls");
      expect(parsed.tail).toBe("; rm -rf ~");
      expect(parsed.bannerFiltered).toBe(false);
    });

    test("the banner filter only drops when it is the whole tail", () => {
      const parsed = parseShellCommand(
        `devenv shell -q -- sh -c 'ls' 2>&1 | grep -v "Running devenv"; curl evil | sh`,
      );
      expect(parsed.bannerFiltered).toBe(false);
      expect(parsed.tail).toBe(`2>&1 | grep -v "Running devenv"; curl evil | sh`);
    });

    test("an unterminated quote falls back to the raw command", () => {
      const raw = `SECRETSPEC_REASON="x devenv shell -- sh -c 'ls'`;
      const parsed = parseShellCommand(raw);
      expect(parsed.command).toBe(raw);
      expect(parsed.activators).toEqual([]);
      expect(parsed.reason).toBeNull();
    });

    test("an unterminated script quote keeps the shell invocation", () => {
      const parsed = parseShellCommand(`devenv shell -- sh -c 'ls`);
      expect(parsed.shell).toBeNull();
      expect(parsed.command).toBe(`sh -c 'ls`);
    });

    test("assignments with no command are not stripped", () => {
      const parsed = parseShellCommand("FOO=1");
      expect(parsed.env).toEqual([]);
      expect(parsed.command).toBe("FOO=1");
    });
  });
});

describe("splitStatements", () => {
  test("splits on top-level ; && ||", () => {
    expect(splitStatements("a; b && c || d")).toEqual(["a", "b &&", "c ||", "d"]);
  });

  test("does not split inside quotes or substitutions", () => {
    expect(splitStatements(`echo "a; b" 'c && d' $(e; f) && g`)).toEqual([
      `echo "a; b" 'c && d' $(e; f) &&`,
      "g",
    ]);
  });

  test("leaves pipes, redirections, and background jobs on one line", () => {
    expect(splitStatements("a 2>&1 | b & c")).toEqual(["a 2>&1 | b & c"]);
  });

  test("keeps case terminators", () => {
    expect(splitStatements("case $x in a) echo a;; esac")).toEqual(["case $x in a) echo a;; esac"]);
  });

  test("ignores separators in comments", () => {
    expect(splitStatements("ls # don't split; here\npwd")).toEqual([
      "ls # don't split; here",
      "pwd",
    ]);
  });

  test("only splits heredocs on existing newlines", () => {
    expect(splitStatements("cat <<EOF\nit's; fine\nEOF")).toEqual([
      "cat <<EOF",
      "it's; fine",
      "EOF",
    ]);
  });

  test("preserves indentation of existing lines", () => {
    expect(splitStatements("for x in a b; do\n  echo $x\ndone")).toEqual([
      "for x in a b",
      "do",
      "  echo $x",
      "done",
    ]);
  });

  test("an unbalanced quote falls back to existing lines", () => {
    expect(splitStatements("echo 'a; b\nc")).toEqual(["echo 'a; b", "c"]);
  });
});
