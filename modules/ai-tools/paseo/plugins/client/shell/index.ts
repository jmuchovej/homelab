import type {
  PluginTimelineRendererContribution,
  PluginTimelineTransformerContribution,
} from "@getpaseo/plugin/client";
import type { AgentTimelineItem } from "@getpaseo/protocol/agent-types";
import { z } from "zod";

import { stripAnsi } from "./ansi";
import { parseShellCommand } from "./parse";
import { ShellRow } from "./row";

const SHELL_ROW_KIND = "shell-command";
const SHELL_ROW_VERSION = 1;

export const ShellRowSchema = z.object({
  raw: z.string(),
  lines: z.array(z.string()),
  reason: z.string().nullable(),
  env: z.array(z.object({ name: z.string(), value: z.string() })),
  activators: z.array(
    z.object({
      kind: z.enum(["secretspec", "devenv", "direnv", "nix-develop"]),
      text: z.string(),
    }),
  ),
  shell: z.string().nullable(),
  tail: z.string().nullable(),
  bannerFiltered: z.boolean(),
  status: z.enum(["running", "completed", "failed", "canceled"]),
  exitCode: z.number().nullable(),
  output: z.string().nullable(),
  error: z.string().nullable(),
});

export type ShellRowData = z.output<typeof ShellRowSchema>;

type ToolCall = Extract<AgentTimelineItem, { type: "tool_call" }>;
type ShellDetail = Extract<ToolCall["detail"], { type: "shell" }>;

export function toShellRow(item: ToolCall, detail: ShellDetail): ShellRowData {
  const raw = detail.command.replace(/\n+$/, "");
  const parsed = parseShellCommand(raw);
  const output = stripAnsi(detail.output ?? "").replace(/^\n+/, "");
  const error = item.status === "failed" ? formatError(item.error) : null;
  return {
    raw,
    lines: parsed.lines,
    reason: parsed.reason,
    env: parsed.env,
    activators: parsed.activators,
    shell: parsed.shell,
    tail: parsed.tail,
    bannerFiltered: parsed.bannerFiltered,
    status: item.status,
    exitCode: detail.exitCode ?? null,
    output: output || null,
    error: error === null ? null : stripAnsi(error),
  };
}

function formatError(error: unknown): string | null {
  if (error === null || error === undefined) return null;
  if (typeof error === "string") return error;
  if (typeof error === "object" && "content" in error && typeof error.content === "string") {
    return error.content;
  }
  try {
    return JSON.stringify(error, null, 2);
  } catch {
    return String(error);
  }
}

export const shellCommandTransformer = {
  id: "shell-command",
  query: { itemType: "tool_call" },
  transform: ({ item }) => {
    if (item.detail.type !== "shell") return undefined;
    return {
      items: [
        {
          type: "plugin",
          kind: SHELL_ROW_KIND,
          version: SHELL_ROW_VERSION,
          data: toShellRow(item, item.detail),
        },
      ],
    };
  },
} satisfies PluginTimelineTransformerContribution<"tool_call">;

export const shellCommandRenderer = {
  kind: SHELL_ROW_KIND,
  version: SHELL_ROW_VERSION,
  schema: ShellRowSchema,
  Component: ShellRow,
} satisfies PluginTimelineRendererContribution<typeof ShellRowSchema>;
