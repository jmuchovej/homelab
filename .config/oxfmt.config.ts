import type { OxfmtConfig } from "oxfmt";

export default {
  trailingComma: "all",
  sortPackageJson: true,
  sortImports: true,
  sortTailwindcss: true,
  bracketSameLine: true,
  singleQuote: false,
  vueIndentScriptAndStyle: true,
  tabWidth: 2,
  printWidth: 100,
  proseWrap: "preserve",
} satisfies OxfmtConfig;
