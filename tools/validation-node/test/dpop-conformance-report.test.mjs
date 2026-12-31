import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  evaluateConformance,
  parseArgs,
  parseJunitXml,
  renderMarkdownReport,
  runCli,
  writeIfChangedAtomically,
} from "../src/bin/dpop-conformance-report.mjs";

test("parseArgs parses valid flags and rejects invalid or missing values", () => {
  const parsed = parseArgs([
    "--results-dir", "res",
    "--out-dir", "out",
    "--min-tests", "12",
    "--suite-filter", "CustomSuite",
  ]);
  assert.equal(parsed.resultsDir, "res");
  assert.equal(parsed.outDir, "out");
  assert.equal(parsed.minTests, 12);
  assert.equal(parsed.suiteFilter, "CustomSuite");

  assert.throws(() => parseArgs(["--results-dir"]), /Missing value for --results-dir/);
  assert.throws(() => parseArgs(["--out-dir"]), /Missing value for --out-dir/);
  assert.throws(() => parseArgs(["--min-tests"]), /Missing value for --min-tests/);
  assert.throws(() => parseArgs(["--min-tests", "0"]), /Invalid --min-tests/);
  assert.throws(() => parseArgs(["--suite-filter"]), /Missing value for --suite-filter/);
  assert.throws(() => parseArgs(["--unknown"]), /Unknown argument/);
});

test("parseJunitXml parses passed, failed, error, and skipped test cases", () => {
  const xml = `
    <testsuite name="DpopRfc9449ConformanceTest" tests="4" failures="1" errors="1" skipped="1">
      <testcase classname="Suite" name="passTest"/>
      <testcase classname="Suite" name="failTest"><failure message="boom"/></testcase>
      <testcase classname="Suite" name="errTest"><error message="err"/></testcase>
      <testcase classname="Suite" name="skipTest"><skipped/></testcase>
    </testsuite>`;
  const parsed = parseJunitXml(xml, "TEST-DpopRfc9449ConformanceTest.xml");
  assert.equal(parsed.suites.length, 1);
  assert.equal(parsed.cases.length, 4);
  const statuses = new Map(parsed.cases.map((c) => [c.name, c.status]));
  assert.equal(statuses.get("passTest"), "PASSED");
  assert.equal(statuses.get("failTest"), "FAILED");
  assert.equal(statuses.get("errTest"), "ERROR");
  assert.equal(statuses.get("skipTest"), "SKIPPED");
});

test("evaluateConformance rejects empty dir, under-threshold counts, errors, and generates Markdown on pass", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "dpop-report-unit-"));
  try {
    const emptyRes = evaluateConformance(tmpDir, { minTests: 5 });
    assert.equal(emptyRes.status, "FAIL");
    assert.ok(emptyRes.violations.some((v) => v.code === "CONFORMANCE_XML_MISSING"));

    fs.writeFileSync(
      path.join(tmpDir, "TEST-DpopRfc9449ConformanceTest.xml"),
      `<testsuite name="DpopRfc9449ConformanceTest" tests="3" failures="0" errors="1" skipped="0"></testsuite>`,
      "utf8",
    );
    const errRes = evaluateConformance(tmpDir, { minTests: 5 });
    assert.equal(errRes.status, "FAIL");
    const codes = new Set(errRes.violations.map((v) => v.code));
    assert.ok(codes.has("MIN_TESTS_NOT_MET"));
    assert.ok(codes.has("CONFORMANCE_ERRORS"));

    fs.writeFileSync(
      path.join(tmpDir, "TEST-DpopRfc9449ConformanceTest.xml"),
      `<testsuite name="DpopRfc9449ConformanceTest" tests="15" failures="0" errors="0" skipped="0">
        <testcase classname="DpopRfc9449ConformanceTest" name="okCase"/>
      </testsuite>`,
      "utf8",
    );
    const okRes = evaluateConformance(tmpDir, { minTests: 15 });
    assert.equal(okRes.status, "PASS");
    assert.equal(okRes.passedTests, 15);
    const md = renderMarkdownReport(okRes);
    assert.match(md, /RFC 9449 \/ FAPI 2\.0 DPoP Conformance Report/);
    assert.match(md, /\| DpopRfc9449ConformanceTest \| 15 \| 0 \| 0 \| 0 \|/);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("runCli and writeIfChangedAtomically support idempotent pass and fail-closed error exit", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "dpop-cli-unit-"));
  try {
    const xmlDir = path.join(tmpDir, "xml");
    const outDir = path.join(tmpDir, "out");
    fs.mkdirSync(xmlDir, { recursive: true });
    fs.writeFileSync(
      path.join(xmlDir, "TEST-DpopRfc9449ConformanceTest.xml"),
      `<testsuite name="DpopRfc9449ConformanceTest" tests="15" failures="0" errors="0" skipped="0"></testsuite>`,
      "utf8",
    );
    assert.equal(runCli(["--results-dir", xmlDir, "--out-dir", outDir, "--min-tests", "15"]), 0);
    const jsonPath = path.join(outDir, "dpop-conformance-report.json");
    const second = writeIfChangedAtomically(jsonPath, fs.readFileSync(jsonPath, "utf8"));
    assert.equal(second.written, false);

    assert.equal(runCli(["--results-dir", path.join(tmpDir, "nope"), "--out-dir", outDir, "--min-tests", "15"]), 1);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
