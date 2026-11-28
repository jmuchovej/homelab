import { describe, expect, test } from "bun:test";

import { stripAnsi } from "./ansi";

describe("stripAnsi", () => {
  test("drops colour codes", () => {
    expect(stripAnsi("\u001b[31mdirenv: error\u001b[0m")).toBe("direnv: error");
  });

  test("drops direnv's leading reset", () => {
    expect(stripAnsi("\u001b[0mdirenv: loading ~/x/.envrc")).toBe("direnv: loading ~/x/.envrc");
  });

  test("drops cursor and erase sequences", () => {
    expect(stripAnsi("\u001b[2K\u001b[1Gdone")).toBe("done");
  });

  test("drops OSC hyperlinks, keeping their text", () => {
    expect(stripAnsi("\u001b]8;;https://example.com\u001b\\link\u001b]8;;\u001b\\")).toBe("link");
  });

  test("drops BEL-terminated OSC titles", () => {
    expect(stripAnsi("\u001b]0;title\u0007text")).toBe("text");
  });

  test("drops two-character escapes", () => {
    expect(stripAnsi("\u001b7saved\u001b8")).toBe("saved");
  });

  test("leaves text without escapes alone", () => {
    const text = "[0m is literal here, and so is [31m";
    expect(stripAnsi(text)).toBe(text);
  });
});
