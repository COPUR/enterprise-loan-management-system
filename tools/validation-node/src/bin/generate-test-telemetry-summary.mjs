import fs from "node:fs";
import path from "node:path";
import { XMLParser } from "fast-xml-parser";
import { resolveRoot } from "../lib/io.mjs";

function discoverResultFiles(rootPath) {
  const files = [];
  const stack = [rootPath];
  while (stack.length > 0) {
    const current = stack.pop();
    const entries = fs.readdirSync(current, { withFileTypes: true });
    for (const entry of entries) {
      const full = path.join(current, entry.name);
      if (entry.isDirectory()) {
        stack.push(full);
        continue;
      }
      if (entry.isFile() && full.includes(`${path.sep}build${path.sep}test-results${path.sep}test${path.sep}`) && full.endsWith(".xml")) {
        files.push(full);
      }
    }
  }
  return files.sort();
}

function moduleFromResultPath(filePath, rootPath) {
  const rel = path.relative(rootPath, filePath);
  const parts = rel.split(path.sep);
  const buildIndex = parts.indexOf("build");
  if (buildIndex < 0) {
    return ".";
  }
  const moduleParts = parts.slice(0, buildIndex);
  return moduleParts.length > 0 ? moduleParts.join("/") : ".";
}

function parseIntSafe(value) {
  const parsed = Number.parseInt(String(value ?? "0"), 10);
  return Number.isFinite(parsed) ? parsed : 0;
}

function parseFloatSafe(value) {
  const parsed = Number.parseFloat(String(value ?? "0"));
  return Number.isFinite(parsed) ? parsed : 0;
}

function arrayify(value) {
  if (value === undefined || value === null) {
    return [];
  }
  return Array.isArray(value) ? value : [value];
}

function parseSuite(xmlContent) {
  const parser = new XMLParser({
    ignoreAttributes: false,
    attributeNamePrefix: "",
    parseTagValue: false
  });
  const parsed = parser.parse(xmlContent);
  if (parsed.testsuite) {
    return parsed.testsuite;
  }
  if (parsed.testsuites?.testsuite) {
    const suites = arrayify(parsed.testsuites.testsuite);
    return suites[0] ?? null;
  }
  return null;
}

function parseSuiteStats(suite) {
  return {
    tests: parseIntSafe(suite?.tests),
    failures: parseIntSafe(suite?.failures),
    errors: parseIntSafe(suite?.errors),
    skipped: parseIntSafe(suite?.skipped),
    durationSeconds: parseFloatSafe(suite?.time)
  };
}

function extractFailures(suite, moduleName, sourceFile) {
  const failures = [];
  const testcases = arrayify(suite?.testcase);
  for (const testcase of testcases) {
    const className = testcase?.classname ?? "unknown";
    const testName = testcase?.name ?? "unknown";
    const testcaseId = `${className}#${testName}`;

    for (const tag of ["failure", "error"]) {
      const hit = testcase?.[tag];
      if (!hit) {
        continue;
      }
      const messageRaw = hit?.message ?? hit?.["#text"] ?? "";
      const message = String(messageRaw).trim().slice(0, 240);
      failures.push({
        module: moduleName,
        testcase: testcaseId,
        message,
        sourceFile
      });
      break;
    }
  }
  return failures;
}

export function collectReport(rootPath) {
  const resultFiles = discoverResultFiles(rootPath);
  const moduleStats = new Map();
  const failures = [];

  for (const xmlFile of resultFiles) {
    const moduleName = moduleFromResultPath(xmlFile, rootPath);
    let suite;
    try {
      suite = parseSuite(fs.readFileSync(xmlFile, "utf8"));
    } catch {
      continue;
    }
    if (!suite || typeof suite !== "object") {
      continue;
    }
    const stats = parseSuiteStats(suite);
    const current = moduleStats.get(moduleName) ?? {
      tests: 0,
      failures: 0,
      errors: 0,
      skipped: 0,
      durationSeconds: 0
    };
    current.tests += stats.tests;
    current.failures += stats.failures;
    current.errors += stats.errors;
    current.skipped += stats.skipped;
    current.durationSeconds += stats.durationSeconds;
    moduleStats.set(moduleName, current);

    const relativeSource = path.relative(rootPath, xmlFile);
    failures.push(...extractFailures(suite, moduleName, relativeSource));
  }

  return {
    resultFiles,
    moduleStats,
    failures
  };
}

function totals(moduleStats) {
  const total = {
    tests: 0,
    failures: 0,
    errors: 0,
    skipped: 0,
    durationSeconds: 0
  };
  for (const stats of moduleStats.values()) {
    total.tests += stats.tests;
    total.failures += stats.failures;
    total.errors += stats.errors;
    total.skipped += stats.skipped;
    total.durationSeconds += stats.durationSeconds;
  }
  return total;
}

export function formatMarkdown(report, topFailures) {
  if (report.resultFiles.length === 0) {
    return [
      "## CI Test Telemetry",
      "- No JUnit XML test result files were found under `**/build/test-results/test/*.xml`.",
      ""
    ].join("\n");
  }

  const total = totals(report.moduleStats);
  const lines = [
    "## CI Test Telemetry",
    `- Result files scanned: \`${report.resultFiles.length}\``,
    `- Total tests: \`${total.tests}\``,
    `- Failed tests: \`${total.failures + total.errors}\` (failures: \`${total.failures}\`, errors: \`${total.errors}\`)`,
    `- Skipped tests: \`${total.skipped}\``,
    `- Total test duration: \`${total.durationSeconds.toFixed(2)}s\``,
    "",
    "### Module Breakdown",
    "| Module | Tests | Failed | Skipped | Duration (s) |",
    "| --- | ---: | ---: | ---: | ---: |"
  ];

  const orderedModules = Array.from(report.moduleStats.entries())
    .sort((left, right) => {
      const leftFail = left[1].failures + left[1].errors;
      const rightFail = right[1].failures + right[1].errors;
      if (leftFail !== rightFail) {
        return rightFail - leftFail;
      }
      return right[1].tests - left[1].tests;
    });

  for (const [moduleName, stats] of orderedModules) {
    lines.push(`| \`${moduleName}\` | ${stats.tests} | ${stats.failures + stats.errors} | ${stats.skipped} | ${stats.durationSeconds.toFixed(2)} |`);
  }

  if (report.failures.length > 0) {
    const counter = new Map();
    const byTestcase = new Map();
    for (const failure of report.failures) {
      counter.set(failure.testcase, (counter.get(failure.testcase) ?? 0) + 1);
      const list = byTestcase.get(failure.testcase) ?? [];
      list.push(failure);
      byTestcase.set(failure.testcase, list);
    }

    const ordered = Array.from(counter.entries())
      .sort((left, right) => right[1] - left[1])
      .slice(0, topFailures);

    lines.push("");
    lines.push(`### Top Failure Hotspots (Top ${topFailures})`);
    lines.push("| Test Case | Hits | Module | Message |");
    lines.push("| --- | ---: | --- | --- |");
    for (const [testcase, count] of ordered) {
      const first = byTestcase.get(testcase)?.[0];
      const message = String(first?.message ?? "n/a").replaceAll("\n", " ").replaceAll("|", "\\|");
      lines.push(`| \`${testcase}\` | ${count} | \`${first?.module ?? "unknown"}\` | ${message || "n/a"} |`);
    }
  } else {
    lines.push("");
    lines.push("### Top Failure Hotspots");
    lines.push("- No failing test cases detected.");
  }

  lines.push("");
  return lines.join("\n");
}

function parseArgs(argv) {
  const args = { root: ".", topFailures: 10 };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    } else if (argv[i] === "--top-failures" && argv[i + 1]) {
      const parsed = Number.parseInt(argv[++i], 10);
      if (Number.isFinite(parsed)) {
        args.topFailures = parsed;
      }
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const args = parseArgs(argv);
  const rootPath = resolveRoot(args.root);
  const report = collectReport(rootPath);
  process.stdout.write(formatMarkdown(report, Math.max(args.topFailures, 1)));
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
