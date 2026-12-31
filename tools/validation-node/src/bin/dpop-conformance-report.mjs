#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";

const TESTSUITE_TAG_RE = /<testsuite\b([^>]*)>/g;
const ATTR_RE = /([A-Za-z0-9_:-]+)="([^"]*)"/g;
const TESTCASE_RE = /<testcase\b([^>]*?)(?:\/>|>([\s\S]*?)<\/testcase>)/g;

export function parseArgs(argv) {
  const options = {
    resultsDir: "amanahfi-platform/api-gateway/build/test-results/test",
    outDir: "build/reports/dpop-conformance",
    minTests: 15,
    suiteFilter: "DpopRfc9449ConformanceTest",
  };

  for (let i = 0; i < argv.length; i += 1) {
    const token = argv[i];
    if (token === "--results-dir") {
      if (i + 1 >= argv.length) throw new Error("Missing value for --results-dir");
      options.resultsDir = argv[i + 1];
      i += 1;
    } else if (token === "--out-dir") {
      if (i + 1 >= argv.length) throw new Error("Missing value for --out-dir");
      options.outDir = argv[i + 1];
      i += 1;
    } else if (token === "--min-tests") {
      if (i + 1 >= argv.length) throw new Error("Missing value for --min-tests");
      const parsed = Number.parseInt(argv[i + 1], 10);
      if (!Number.isInteger(parsed) || parsed < 1) {
        throw new Error(`Invalid --min-tests value: ${argv[i + 1]}`);
      }
      options.minTests = parsed;
      i += 1;
    } else if (token === "--suite-filter") {
      if (i + 1 >= argv.length) throw new Error("Missing value for --suite-filter");
      options.suiteFilter = argv[i + 1];
      i += 1;
    } else {
      throw new Error(`Unknown argument: ${token}`);
    }
  }
  return options;
}

function parseAttributes(rawAttrs) {
  const attrs = {};
  ATTR_RE.lastIndex = 0;
  let match;
  while ((match = ATTR_RE.exec(rawAttrs)) !== null) {
    attrs[match[1]] = match[2];
  }
  return attrs;
}

export function parseJunitXml(xmlContent, fileName) {
  const suites = [];
  TESTSUITE_TAG_RE.lastIndex = 0;
  let suiteMatch;
  while ((suiteMatch = TESTSUITE_TAG_RE.exec(xmlContent)) !== null) {
    const attrs = parseAttributes(suiteMatch[1]);
    suites.push({
      file: fileName,
      name: attrs.name || fileName,
      tests: Number.parseInt(attrs.tests || "0", 10),
      failures: Number.parseInt(attrs.failures || "0", 10),
      errors: Number.parseInt(attrs.errors || "0", 10),
      skipped: Number.parseInt(attrs.skipped || "0", 10),
    });
  }

  const cases = [];
  TESTCASE_RE.lastIndex = 0;
  let caseMatch;
  while ((caseMatch = TESTCASE_RE.exec(xmlContent)) !== null) {
    const attrs = parseAttributes(caseMatch[1]);
    const body = caseMatch[2] || "";
    const status = /<failure\b/.test(body)
      ? "FAILED"
      : /<error\b/.test(body)
        ? "ERROR"
        : /<skipped\b/.test(body)
          ? "SKIPPED"
          : "PASSED";
    cases.push({
      classname: attrs.classname || "",
      name: attrs.name || "",
      status,
    });
  }
  cases.sort((a, b) => `${a.classname}#${a.name}`.localeCompare(`${b.classname}#${b.name}`));
  return { suites, cases };
}

export function evaluateConformance(resultsDir, { minTests = 15, suiteFilter = "DpopRfc9449ConformanceTest" } = {}) {
  const resolvedDir = path.resolve(resultsDir);
  const violations = [];

  if (!fs.existsSync(resolvedDir) || !fs.statSync(resolvedDir).isDirectory()) {
    violations.push({
      code: "RESULTS_DIR_MISSING",
      message: `JUnit XML results directory does not exist: ${resultsDir}`,
    });
    return {
      status: "FAIL",
      standard: "RFC-9449 / FAPI-2.0",
      card: "ELMS-8",
      story: "ST-006",
      minTests,
      totalTests: 0,
      passedTests: 0,
      failures: 0,
      errors: 0,
      skipped: 0,
      suites: [],
      cases: [],
      violations,
    };
  }

  const xmlFiles = fs.readdirSync(resolvedDir)
    .filter((f) => f.endsWith(".xml") && f.includes(suiteFilter))
    .sort();

  if (xmlFiles.length === 0) {
    violations.push({
      code: "CONFORMANCE_XML_MISSING",
      message: `No JUnit XML files matching '${suiteFilter}' found in ${resultsDir}`,
    });
  }

  const allSuites = [];
  const allCases = [];
  for (const fileName of xmlFiles) {
    const content = fs.readFileSync(path.join(resolvedDir, fileName), "utf8");
    const parsed = parseJunitXml(content, fileName);
    allSuites.push(...parsed.suites);
    allCases.push(...parsed.cases);
  }

  const totalTests = allSuites.reduce((sum, s) => sum + s.tests, 0);
  const failures = allSuites.reduce((sum, s) => sum + s.failures, 0);
  const errors = allSuites.reduce((sum, s) => sum + s.errors, 0);
  const skipped = allSuites.reduce((sum, s) => sum + s.skipped, 0);
  const passedTests = Math.max(0, totalTests - failures - errors - skipped);

  if (totalTests < minTests) {
    violations.push({
      code: "MIN_TESTS_NOT_MET",
      message: `Expected at least ${minTests} RFC 9449 DPoP conformance tests, observed ${totalTests}`,
    });
  }
  if (failures > 0) {
    violations.push({
      code: "CONFORMANCE_FAILURES",
      message: `DPoP conformance suite reported ${failures} failure(s)`,
    });
  }
  if (errors > 0) {
    violations.push({
      code: "CONFORMANCE_ERRORS",
      message: `DPoP conformance suite reported ${errors} error(s)`,
    });
  }
  if (skipped > 0) {
    violations.push({
      code: "CONFORMANCE_SKIPPED",
      message: `DPoP conformance suite must not skip tests (skipped=${skipped})`,
    });
  }

  return {
    status: violations.length === 0 ? "PASS" : "FAIL",
    standard: "RFC-9449 / FAPI-2.0",
    card: "ELMS-8",
    story: "ST-006",
    minTests,
    totalTests,
    passedTests,
    failures,
    errors,
    skipped,
    suites: allSuites,
    cases: allCases,
    violations,
  };
}

export function renderMarkdownReport(report) {
  const lines = [
    "# RFC 9449 / FAPI 2.0 DPoP Conformance Report (ELMS-8 / ST-006)",
    "",
    `- **Status**: ${report.status}`,
    `- **Standard**: ${report.standard}`,
    `- **Total Tests**: ${report.totalTests} (minimum required: ${report.minTests})`,
    `- **Passed**: ${report.passedTests}`,
    `- **Failed**: ${report.failures}`,
    `- **Errors**: ${report.errors}`,
    `- **Skipped**: ${report.skipped}`,
    "",
    "## Executed Conformance Suites",
    "",
    "| Suite | Tests | Failures | Errors | Skipped |",
    "| --- | ---: | ---: | ---: | ---: |",
  ];
  for (const suite of report.suites) {
    lines.push(`| ${suite.name} | ${suite.tests} | ${suite.failures} | ${suite.errors} | ${suite.skipped} |`);
  }
  lines.push("");
  return `${lines.join("\n")}\n`;
}

export function writeIfChangedAtomically(filePath, content) {
  if (fs.existsSync(filePath)) {
    const existing = fs.readFileSync(filePath, "utf8");
    if (existing === content) {
      return { written: false, path: filePath };
    }
  }
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  const tmpPath = `${filePath}.tmp-${process.pid}`;
  fs.writeFileSync(tmpPath, content, "utf8");
  fs.renameSync(tmpPath, filePath);
  return { written: true, path: filePath };
}

export function runCli(argv = process.argv.slice(2)) {
  const options = parseArgs(argv);
  const report = evaluateConformance(options.resultsDir, {
    minTests: options.minTests,
    suiteFilter: options.suiteFilter,
  });

  if (report.status !== "PASS") {
    process.stderr.write(
      `FAIL: RFC 9449 DPoP conformance gate failed with ${report.violations.length} violation(s):\n`,
    );
    for (const v of report.violations) {
      process.stderr.write(`  - [${v.code}] ${v.message}\n`);
    }
    return 1;
  }

  const outDir = path.resolve(options.outDir);
  const jsonPath = path.join(outDir, "dpop-conformance-report.json");
  const mdPath = path.join(outDir, "dpop-conformance-report.md");

  writeIfChangedAtomically(jsonPath, `${JSON.stringify(report, null, 2)}\n`);
  writeIfChangedAtomically(mdPath, renderMarkdownReport(report));

  process.stdout.write(
    `PASS: RFC 9449 DPoP conformance suite verified (${report.passedTests}/${report.totalTests} passed, 0 failed, 0 skipped).\n`,
  );
  return 0;
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  try {
    process.exitCode = runCli(process.argv.slice(2));
  } catch (err) {
    process.stderr.write(`ERROR: ${err.message}\n`);
    process.exitCode = 1;
  }
}
