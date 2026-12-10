import type { PluginTimelineItemProps } from "@getpaseo/plugin/client";
import { ScrollView } from "@getpaseo/plugin/client/ui";
import { useMemo, useState } from "react";
import { Platform, Pressable, Text, View } from "react-native";

import type { ShellRowData } from "./index";

type Theme = PluginTimelineItemProps["theme"];

const MONO = Platform.select({
  ios: "Menlo",
  android: "monospace",
  default: "ui-monospace, SFMono-Regular, Menlo, Consolas, monospace",
});
const PREVIEW_LINES = 3;
const OUTPUT_MAX_HEIGHT = 300;

export function ShellRow({ item, theme }: PluginTimelineItemProps<ShellRowData>) {
  const data = item.data;
  const [open, setOpen] = useState(false);
  const styles = useMemo(() => makeStyles(theme), [theme]);

  const command = data.lines.join("\n");
  const status = describeStatus(data, theme);
  const unwrapped =
    data.reason !== null ||
    data.env.length > 0 ||
    data.activators.length > 0 ||
    data.shell !== null ||
    data.bannerFiltered;
  const via = [...data.activators.map((a) => a.text), ...(data.shell ? [data.shell] : [])];

  return (
    <View style={styles.row}>
      <Pressable
        accessibilityRole="button"
        accessibilityState={{ expanded: open }}
        onPress={() => setOpen((value) => !value)}
        style={styles.header}>
        <Text style={[styles.prompt, { color: status.color }]}>$</Text>
        <View style={styles.headerBody}>
          {open ? (
            <Text numberOfLines={1} style={styles.meta}>
              {via.length > 0 ? via.join(" · ") : "shell"}
            </Text>
          ) : (
            <>
              <Text numberOfLines={PREVIEW_LINES} style={styles.command}>
                {command}
              </Text>
              {data.tail ? <Tail tail={data.tail} styles={styles} /> : null}
              {data.reason ? (
                <Text numberOfLines={2} style={styles.reason}>
                  {data.reason}
                </Text>
              ) : null}
            </>
          )}
        </View>
        {status.label ? (
          <Text style={[styles.status, { color: status.color }]}>{status.label}</Text>
        ) : null}
        <Text style={styles.chevron}>{open ? "▾" : "▸"}</Text>
      </Pressable>

      {open ? (
        <View style={styles.body}>
          <Text selectable style={styles.command}>
            {command}
          </Text>
          {data.tail ? <Tail tail={data.tail} styles={styles} /> : null}
          {data.reason ? (
            <Text selectable style={styles.reason}>
              {data.reason}
            </Text>
          ) : null}
          {data.env.length > 0 ? (
            <Text selectable style={styles.meta}>
              {data.env.map((e) => `${e.name}=${e.value}`).join("  ")}
            </Text>
          ) : null}
          {data.output ? (
            <ScrollView nestedScrollEnabled style={styles.output}>
              <Text selectable style={styles.outputText}>
                {data.output}
              </Text>
            </ScrollView>
          ) : null}
          {data.error ? (
            <Text selectable style={[styles.outputText, { color: theme.colors.statusDanger }]}>
              {data.error}
            </Text>
          ) : null}
          {unwrapped ? (
            <Text selectable style={styles.raw}>
              {data.raw}
            </Text>
          ) : null}
        </View>
      ) : null}
    </View>
  );
}

function Tail({ tail, styles }: { tail: string; styles: ReturnType<typeof makeStyles> }) {
  return (
    <Text style={styles.command}>
      <Text style={styles.meta}>outside the wrapper: </Text>
      {tail}
    </Text>
  );
}

function describeStatus(data: ShellRowData, theme: Theme): { label: string | null; color: string } {
  if (data.status === "running") return { label: "running", color: theme.colors.accent };
  if (data.status === "canceled") return { label: "canceled", color: theme.colors.statusWarning };
  if (data.exitCode !== null && data.exitCode !== 0) {
    return { label: `exit ${data.exitCode}`, color: theme.colors.statusDanger };
  }
  if (data.status === "failed") return { label: "failed", color: theme.colors.statusDanger };
  return { label: null, color: theme.colors.foregroundMuted };
}

function makeStyles(theme: Theme) {
  const mono = { fontFamily: MONO, fontSize: 13, lineHeight: 18 };
  return {
    row: { gap: 6, paddingVertical: 4 },
    header: { flexDirection: "row" as const, alignItems: "flex-start" as const, gap: 8 },
    headerBody: { flex: 1, minWidth: 0, gap: 2 },
    prompt: { ...mono, fontWeight: "600" as const },
    command: { ...mono, color: theme.colors.foreground },
    reason: { fontSize: 12, lineHeight: 16, color: theme.colors.foregroundMuted },
    meta: { ...mono, fontSize: 12, color: theme.colors.foregroundMuted },
    status: { ...mono, fontSize: 12 },
    chevron: { ...mono, color: theme.colors.foregroundMuted },
    body: { gap: 6, paddingLeft: 18 },
    output: {
      maxHeight: OUTPUT_MAX_HEIGHT,
      borderRadius: 6,
      borderWidth: 1,
      borderColor: theme.colors.border,
      backgroundColor: theme.colors.surface1,
      padding: 8,
    },
    outputText: { ...mono, fontSize: 12, color: theme.colors.foreground },
    raw: { ...mono, fontSize: 11, lineHeight: 15, color: theme.colors.foregroundMuted },
  };
}
