import fs from "node:fs";
import path from "node:path";
import { resolveRoot } from "../lib/io.mjs";

function parseArgs(argv) {
  const args = { root: ".", threshold: 0.85, modules: [] };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    } else if (argv[i] === "--threshold" && argv[i + 1]) {
      const parsed = Number.parseFloat(argv[++i]);
      if (Number.isFinite(parsed)) {
        args.threshold = parsed;
      }
    } else if (argv[i] === "--module" && argv[i + 1]) {
      args.modules.push(argv[++i]);
    }
  }
  return args;
}

function lineCoverageRatio(reportXmlContent) {
  const regex = /<counter\s+[^>]*type=["']LINE["'][^>]*>/g;
  const matches = reportXmlContent.match(regex) ?? [];
  if (matches.length === 0) {
    return { kind: "missing-line-counter", ratio: 0 };
  }
  const lineCounterTag = matches[matches.length - 1];
  const coveredMatch = lineCounterTag.match(/covered=["']([0-9]+)["']/);
  const missedMatch = lineCounterTag.match(/missed=["']([0-9]+)["']/);
  const covered = Number.parseInt(coveredMatch?.[1] ?? "0", 10);
  const missed = Number.parseInt(missedMatch?.[1] ?? "0", 10);
  const total = covered + missed;
  return { kind: "ok", ratio: total > 0 ? covered / total : 0 };
}

export function coverageGateSummary(rootPath, threshold, modules) {
  const rows = [];
  let failed = false;

  for (const moduleName of modules) {
    const modulePath = moduleName.replace(/^:/, "").replaceAll(":", "/");
    const reportPath = path.join(rootPath, modulePath, "build/reports/jacoco/test/jacocoTestReport.xml");

    if (!fs.existsSync(reportPath)) {
      rows.push([moduleName, "MISSING_REPORT", 0, reportPath]);
      failed = true;
      continue;
    }

    const xmlContent = fs.readFileSync(reportPath, "utf8");
    const coverage = lineCoverageRatio(xmlContent);
    if (coverage.kind === "missing-line-counter") {
      rows.push([moduleName, "MISSING_LINE_COUNTER", 0, reportPath]);
      failed = true;
      continue;
    }

    const status = coverage.ratio >= threshold ? "PASS" : "FAIL";
    if (status !== "PASS") {
      failed = true;
    }
    rows.push([moduleName, status, coverage.ratio, reportPath]);
  }

  const lines = [];
  lines.push("Coverage gate summary");
  lines.push(`Required minimum line coverage: ${(threshold * 100).toFixed(2)}%`);
  rows.forEach(([moduleName, status, ratio, reportPath]) => {
    lines.push(`${moduleName} | ${status} | line=${(ratio * 100).toFixed(2)}% | report=${reportPath}`);
  });

  return { failed, output: `${lines.join("\n")}\n` };
}

export function main(argv = process.argv) {
  const args = parseArgs(argv);
  const rootPath = resolveRoot(args.root);
  const { failed, output } = coverageGateSummary(rootPath, args.threshold, args.modules);
  process.stdout.write(output);
  return failed ? 1 : 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
