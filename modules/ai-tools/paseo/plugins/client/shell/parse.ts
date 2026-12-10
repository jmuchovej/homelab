export type ActivatorKind = "secretspec" | "devenv" | "direnv" | "nix-develop";
export type Activator = { kind: ActivatorKind; text: string };
export type EnvAssignment = { name: string; value: string };

export type ParsedShellCommand = {
  /** What the agent meant to run: the command with its wrappers and `sh -c` quoting removed. */
  command: string;
  /** `command`, one top-level statement per line. */
  lines: string[];
  reason: string | null;
  env: EnvAssignment[];
  activators: Activator[];
  /** The `sh -c` invocation whose script became `command`. */
  shell: string | null;
  /** Text after an unwrapped `sh -c` script. */
  tail: string | null;
  bannerFiltered: boolean;
};

class UnterminatedQuote extends Error {}

type Word = { value: string; start: number; end: number };
type ActivatorMatch = {
  kind: ActivatorKind;
  start: number;
  end: number;
  command: number;
  reason?: string;
};

const REASON_VAR = "SECRETSPEC_REASON";
const ASSIGNMENT = /^([A-Za-z_][A-Za-z0-9_]*)=/;
const SHELLS = new Set(["sh", "bash", "zsh", "dash"]);
const WORD_BREAK = new Set([" ", "\t", "\n", ";", "&", "|", "<", ">", "(", ")"]);
// Dropped only when it is the ENTIRE remainder: anything chained after it must stay visible.
const BANNER_TAIL = /^2>&1\s*\|\s*grep\s+-v\s+(["'])Running devenv\1$/;
const BANNER_SUFFIX = /\s+2>&1\s*\|\s*grep\s+-v\s+(["'])Running devenv\1$/;

export function parseShellCommand(raw: string): ParsedShellCommand {
  try {
    return decompose(raw) ?? plain(raw);
  } catch (error) {
    if (error instanceof UnterminatedQuote) return plain(raw);
    throw error;
  }
}

function plain(command: string): ParsedShellCommand {
  return {
    command,
    lines: splitStatements(command),
    reason: null,
    env: [],
    activators: [],
    shell: null,
    tail: null,
    bannerFiltered: false,
  };
}

function decompose(raw: string): ParsedShellCommand | null {
  let pos = 0;
  let reason: string | null = null;
  const env: EnvAssignment[] = [];
  for (let word = readWord(raw, pos); word; word = readWord(raw, pos)) {
    const name = ASSIGNMENT.exec(raw.slice(word.start, word.end))?.[1];
    if (!name) break;
    const value = word.value.slice(name.length + 1);
    if (name === REASON_VAR) reason = value;
    else env.push({ name, value });
    pos = word.end;
  }
  const start = peekWord(raw, pos);
  if (start === null) return null;
  pos = start;

  const activators: Activator[] = [];
  for (let match = readActivator(raw, pos); match; match = readActivator(raw, pos)) {
    activators.push({ kind: match.kind, text: raw.slice(match.start, match.end) });
    if (reason === null && match.reason !== undefined) reason = match.reason;
    pos = match.command;
  }

  const rest = raw.slice(pos).trimEnd();
  let command = rest;
  let shell: string | null = null;
  let tail: string | null = null;
  let bannerFiltered = false;

  const script = readShellScript(rest);
  if (script) {
    command = script.script;
    shell = script.shell;
    if (BANNER_TAIL.test(script.tail)) bannerFiltered = true;
    else if (script.tail) tail = script.tail;
  } else if (activators.length > 0 && BANNER_SUFFIX.test(rest)) {
    command = rest.replace(BANNER_SUFFIX, "");
    bannerFiltered = true;
  }

  const unchanged =
    reason === null && env.length === 0 && activators.length === 0 && shell === null;
  if (unchanged && !bannerFiltered) return null;

  return {
    command,
    lines: splitStatements(command),
    reason,
    env,
    activators,
    shell,
    tail,
    bannerFiltered,
  };
}

function readActivator(s: string, pos: number): ActivatorMatch | null {
  for (const read of [readSecretspec, readDevenv, readDirenv, readNixDevelop]) {
    const match = read(s, pos);
    if (match) return match;
  }
  return null;
}

function withCommand(
  kind: ActivatorKind,
  s: string,
  start: number,
  end: number,
  reason?: string,
): ActivatorMatch | null {
  const command = peekWord(s, end);
  return command === null ? null : { kind, start, end, command, reason };
}

// `secretspec run [flags] -- <cmd>`; flags take values, so `--` is required.
function readSecretspec(s: string, pos: number): ActivatorMatch | null {
  const head = readWord(s, pos);
  if (head?.value !== "secretspec") return null;
  const run = readWord(s, head.end);
  if (run?.value !== "run") return null;
  let reason: string | undefined;
  for (let word = readWord(s, run.end); word; word = readWord(s, word.end)) {
    if (word.value === "--") return withCommand("secretspec", s, head.start, word.end, reason);
    if (word.value === "--reason") {
      const value = readWord(s, word.end);
      if (!value) return null;
      reason = value.value;
      word = value;
    } else if (word.value.startsWith("--reason=")) {
      reason = word.value.slice("--reason=".length);
    }
  }
  return null;
}

// `devenv [flags] shell [flags] [--] <cmd>`: the first non-flag word starts the command.
function readDevenv(s: string, pos: number): ActivatorMatch | null {
  const head = readWord(s, pos);
  if (head?.value !== "devenv") return null;
  let word = readWord(s, head.end);
  while (word?.value.startsWith("-")) word = readWord(s, word.end);
  if (word?.value !== "shell") return null;
  let end = word.end;
  for (let flag = readWord(s, end); flag?.value.startsWith("-"); flag = readWord(s, end)) {
    end = flag.end;
    if (flag.value === "--") break;
  }
  return withCommand("devenv", s, head.start, end);
}

function readDirenv(s: string, pos: number): ActivatorMatch | null {
  const head = readWord(s, pos);
  if (head?.value !== "direnv") return null;
  const exec = readWord(s, head.end);
  if (exec?.value !== "exec") return null;
  const dir = readWord(s, exec.end);
  if (!dir) return null;
  return withCommand("direnv", s, head.start, dir.end);
}

function readNixDevelop(s: string, pos: number): ActivatorMatch | null {
  const head = readWord(s, pos);
  if (head?.value !== "nix") return null;
  const develop = readWord(s, head.end);
  if (develop?.value !== "develop") return null;
  for (let word = readWord(s, develop.end); word; word = readWord(s, word.end)) {
    if (word.value === "-c" || word.value === "--command") {
      return withCommand("nix-develop", s, head.start, word.end);
    }
  }
  return null;
}

function readShellScript(s: string): { shell: string; script: string; tail: string } | null {
  try {
    const name = readWord(s, 0);
    if (!name || !SHELLS.has(name.value.slice(name.value.lastIndexOf("/") + 1))) return null;
    let flag = readWord(s, name.end);
    while (flag && /^-[a-z]+$/.test(flag.value) && !flag.value.includes("c")) {
      flag = readWord(s, flag.end);
    }
    if (!flag || !/^-[a-z]*c[a-z]*$/.test(flag.value)) return null;
    const script = readWord(s, flag.end);
    if (!script) return null;
    return {
      shell: s.slice(name.start, flag.end),
      script: script.value,
      tail: s.slice(script.end).trim(),
    };
  } catch (error) {
    if (error instanceof UnterminatedQuote) return null;
    throw error;
  }
}

function skipBlanks(s: string, i: number): number {
  while (i < s.length && (s[i] === " " || s[i] === "\t")) i++;
  return i;
}

/** Start of the next word, or null at the end or at an operator. */
function peekWord(s: string, from: number): number | null {
  const at = skipBlanks(s, from);
  return at < s.length && !WORD_BREAK.has(s[at]) ? at : null;
}

/** One shell word with its quoting decoded; throws UnterminatedQuote. */
function readWord(s: string, from: number): Word | null {
  const start = peekWord(s, from);
  if (start === null) return null;
  let value = "";
  let i = start;
  while (i < s.length && !WORD_BREAK.has(s[i])) {
    const c = s[i];
    if (c === "'") {
      const close = s.indexOf("'", i + 1);
      if (close === -1) throw new UnterminatedQuote();
      value += s.slice(i + 1, close);
      i = close + 1;
    } else if (c === '"') {
      i++;
      for (;;) {
        if (i >= s.length) throw new UnterminatedQuote();
        const d = s[i];
        if (d === '"') {
          i++;
          break;
        }
        if (d === "\\" && i + 1 < s.length && '$`"\\\n'.includes(s[i + 1])) {
          if (s[i + 1] !== "\n") value += s[i + 1];
          i += 2;
        } else {
          value += d;
          i++;
        }
      }
    } else if (c === "\\") {
      if (i + 1 < s.length && s[i + 1] !== "\n") value += s[i + 1];
      i = Math.min(i + 2, s.length);
    } else if (c === "$" && s[i + 1] === "(") {
      const close = matchParen(s, i + 1);
      value += s.slice(i, close + 1);
      i = close + 1;
    } else if (c === "`") {
      const close = s.indexOf("`", i + 1);
      if (close === -1) throw new UnterminatedQuote();
      value += s.slice(i, close + 1);
      i = close + 1;
    } else {
      value += c;
      i++;
    }
  }
  return { value, start, end: i };
}

function matchParen(s: string, open: number): number {
  let depth = 0;
  for (let i = open; i < s.length; i++) {
    const c = s[i];
    if (c === "'" || c === '"') {
      const close = s.indexOf(c, i + 1);
      if (close === -1) break;
      i = close;
    } else if (c === "(") {
      depth++;
    } else if (c === ")" && --depth === 0) {
      return i;
    }
  }
  throw new UnterminatedQuote();
}

/**
 * Breaks a script at top-level `;`, `&&`, `||`, and newlines, for display.
 * Every line is still valid shell: a newline stands in for `;`, and `&&`/`||` stay at the end of
 * their line. Any doubt (a heredoc, an unbalanced quote) keeps only the script's own newlines.
 */
export function splitStatements(script: string): string[] {
  const byExistingLines = () =>
    script
      .split("\n")
      .map((line) => line.trimEnd())
      .filter((line) => line.trim() !== "");
  if (script.includes("<<")) return byExistingLines();

  const lines: string[] = [];
  let current = "";
  let quote: string | null = null;
  let depth = 0;
  let i = 0;
  const push = () => {
    if (current.trim() !== "") lines.push(current.trimEnd());
    current = "";
  };

  while (i < script.length) {
    const c = script[i];
    if (quote) {
      if (c === "\\" && quote !== "'" && i + 1 < script.length) {
        current += c + script[i + 1];
        i += 2;
        continue;
      }
      if (c === quote) quote = null;
      current += c;
      i++;
      continue;
    }
    if (c === "\\" && i + 1 < script.length) {
      current += c + script[i + 1];
      i += 2;
      continue;
    }
    if (c === "'" || c === '"' || c === "`") {
      quote = c;
    } else if (c === "#" && (current === "" || /[\s;&|()]$/.test(current))) {
      const newline = script.indexOf("\n", i);
      const end = newline === -1 ? script.length : newline;
      current += script.slice(i, end);
      i = end;
      continue;
    } else if (c === "(" || c === "{") {
      depth++;
    } else if (c === ")" || c === "}") {
      depth = Math.max(0, depth - 1);
    } else if (depth === 0 && c === "\n") {
      push();
      i++;
      continue;
    } else if (depth === 0 && c === ";") {
      if (script[i + 1] === ";") {
        current += ";;";
        i += 2;
        continue;
      }
      push();
      i = skipBlanks(script, i + 1);
      continue;
    } else if (depth === 0 && (c === "&" || c === "|") && script[i + 1] === c) {
      current = `${current.trimEnd()} ${c}${c}`;
      push();
      i = skipBlanks(script, i + 2);
      continue;
    }
    current += c;
    i++;
  }
  if (quote) return byExistingLines();
  push();
  return lines;
}
