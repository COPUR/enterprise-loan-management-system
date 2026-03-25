import { resolveRoot } from "../lib/io.mjs";
import { collectStrictMtlsIssues } from "./repo-governance-validator.mjs";

function parseArgs(argv) {
  const args = { root: "." };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    }
  }
  return args;
}

export function validateStrictMtlsBaseline(rootPath) {
  return collectStrictMtlsIssues(rootPath);
}

export function main(argv = process.argv) {
  const { root } = parseArgs(argv);
  const issues = validateStrictMtlsBaseline(resolveRoot(root));
  if (issues.length > 0) {
    console.log("Strict mTLS baseline validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("Strict mTLS baseline validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
