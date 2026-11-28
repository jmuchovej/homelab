import type { PluginClientContext } from "@getpaseo/plugin/client";

import { shellCommandRenderer, shellCommandTransformer } from "./client/shell";

export default function contribute(client: PluginClientContext) {
  const disposers = [
    client.addTimelineTransformer(shellCommandTransformer),
    client.addTimelineRenderer(shellCommandRenderer),
  ];
  return () => {
    for (const dispose of disposers) dispose();
  };
}
