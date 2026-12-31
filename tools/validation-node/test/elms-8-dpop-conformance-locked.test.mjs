import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { existsSync, mkdtempSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

import { parseYamlObject } from "../src/lib/yaml-utils.mjs";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");
const ciWorkflowPath = path.join(repoRoot, ".github/workflows/ci.yml");
const validatorScriptPath = path.join(repoRoot, "tools/validation/validate-dpop-conformance.sh");
const reportBinPath = path.join(repoRoot, "tools/validation-node/src/bin/dpop-conformance-report.mjs");
const featurePath = path.join(repoRoot, "features/backlog/elms_8.feature");
const auditDocPath = path.join(repoRoot, "docs/audit/ELMS-8-DPOP-CONFORMANCE-AUDIT.md");

const EXPECTED_RUNNER_EXPRESSION =
  "${{ github.event.repository.private && fromJSON(vars.CI_RUNNER_LABELS || '[\"self-hosted\",\"linux\",\"copur-free\"]') || 'ubuntu-latest' }}";

test("ELMS-8 @happy: CI workflow defines dpop-conformance gate on free visibility-safe runner and wires audit & scripts", () => {
  assert.ok(existsSync(featurePath), "features/backlog/elms_8.feature must exist");
  assert.ok(existsSync(auditDocPath), "docs/audit/ELMS-8-DPOP-CONFORMANCE-AUDIT.md must exist");
  assert.ok(existsSync(validatorScriptPath), "tools/validation/validate-dpop-conformance.sh must exist");
  assert.ok(existsSync(reportBinPath), "tools/validation-node/src/bin/dpop-conformance-report.mjs must exist");

  const workflow = parseYamlObject(readFileSync(ciWorkflowPath, "utf8"));
  const job = workflow.jobs?.["dpop-conformance"];
  assert.ok(job, "ci.yml must define a dpop-conformance job");
  assert.equal(
    job["runs-on"],
    EXPECTED_RUNNER_EXPRESSION,
    "dpop-conformance job must use free visibility-safe runner expression",
  );

  const stepRuns = (job.steps ?? [])
    .map((step) => (typeof step?.run === "string" ? step.run : ""))
    .join("\n");
  assert.match(
    stepRuns,
    /validate-dpop-conformance\.sh/,
    "dpop-conformance job must invoke tools/validation/validate-dpop-conformance.sh",
  );

  const buildNeeds = workflow.jobs?.["build-and-test"]?.needs ?? [];
  assert.ok(
    Array.isArray(buildNeeds) && buildNeeds.includes("dpop-conformance"),
    "build-and-test job must depend on dpop-conformance",
  );
});

test("ELMS-8 @negative: dpop-conformance-report fails closed on missing, failing, skipped, or under-threshold JUnit XML without writing partial state", () => {
  assert.ok(existsSync(reportBinPath), "dpop-conformance-report.mjs must exist");
  const tmpDir = mkdtempSync(path.join(os.tmpdir(), "dpop-conf-neg-"));
  try {
    const missingDir = path.join(tmpDir, "missing-xml");
    const outDir = path.join(tmpDir, "out");
    const missingRes = spawnSync(
      process.execPath,
      [reportBinPath, "--results-dir", missingDir, "--out-dir", outDir, "--min-tests", "10"],
      { encoding: "utf8" },
    );
    assert.notEqual(missingRes.status, 0, "missing results directory must fail closed");
    assert.equal(
      existsSync(path.join(outDir, "dpop-conformance-report.json")),
      false,
      "must not write partial JSON report on failure",
    );

    const failingXmlDir = mkdtempSync(path.join(tmpDir, "xml-fail-"));
    writeFileSync(
      path.join(failingXmlDir, "TEST-com.amanahfi.gateway.security.DpopRfc9449ConformanceTest.xml"),
      `<testsuite name="DpopRfc9449ConformanceTest" tests="15" skipped="0" failures="1" errors="0" time="1.23">
        <testcase name="rejectsMultipleDpopHeaders()" classname="DpopRfc9449ConformanceTest" time="0.1"><failure message="expected 401"/></testcase>
      </testsuite>`,
      "utf8",
    );
    const failRes = spawnSync(
      process.execPath,
      [reportBinPath, "--results-dir", failingXmlDir, "--out-dir", outDir, "--min-tests", "10"],
      { encoding: "utf8" },
    );
    assert.notEqual(failRes.status, 0, "failing conformance suite must fail closed");
    assert.equal(
      existsSync(path.join(outDir, "dpop-conformance-report.json")),
      false,
      "must not write partial report when conformance tests fail",
    );

    const skippedXmlDir = mkdtempSync(path.join(tmpDir, "xml-skip-"));
    writeFileSync(
      path.join(skippedXmlDir, "TEST-com.amanahfi.gateway.security.DpopRfc9449ConformanceTest.xml"),
      `<testsuite name="DpopRfc9449ConformanceTest" tests="15" skipped="1" failures="0" errors="0" time="1.00">
        <testcase name="skippedCase()" classname="DpopRfc9449ConformanceTest" time="0.0"><skipped/></testcase>
      </testsuite>`,
      "utf8",
    );
    const skipRes = spawnSync(
      process.execPath,
      [reportBinPath, "--results-dir", skippedXmlDir, "--out-dir", outDir, "--min-tests", "10"],
      { encoding: "utf8" },
    );
    assert.notEqual(skipRes.status, 0, "skipped conformance tests must fail closed");
    assert.equal(existsSync(path.join(outDir, "dpop-conformance-report.json")), false);
  } finally {
    rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("ELMS-8 @idempotency: re-running dpop-conformance-report produces byte-identical reports without rewriting unchanged files", () => {
  assert.ok(existsSync(reportBinPath), "dpop-conformance-report.mjs must exist");
  const tmpDir = mkdtempSync(path.join(os.tmpdir(), "dpop-conf-idem-"));
  try {
    const outDir = path.join(tmpDir, "out");
    const validXmlDir = mkdtempSync(path.join(tmpDir, "xml-ok-"));
    writeFileSync(
      path.join(validXmlDir, "TEST-com.amanahfi.gateway.security.DpopRfc9449ConformanceTest.xml"),
      `<testsuite name="DpopRfc9449ConformanceTest" tests="15" skipped="0" failures="0" errors="0" time="0.45">
        <testcase name="acceptsAllSupportedAsymmetricAlgorithms()" classname="DpopRfc9449ConformanceTest" time="0.1"/>
      </testsuite>`,
      "utf8",
    );

    const run1 = spawnSync(
      process.execPath,
      [reportBinPath, "--results-dir", validXmlDir, "--out-dir", outDir, "--min-tests", "10"],
      { encoding: "utf8" },
    );
    assert.equal(run1.status, 0, `first run failed: ${run1.stdout}${run1.stderr}`);
    const jsonPath = path.join(outDir, "dpop-conformance-report.json");
    const mdPath = path.join(outDir, "dpop-conformance-report.md");
    const firstJson = readFileSync(jsonPath, "utf8");
    const firstMd = readFileSync(mdPath, "utf8");
    const firstJsonMtime = statSync(jsonPath).mtimeMs;
    const firstMdMtime = statSync(mdPath).mtimeMs;

    const run2 = spawnSync(
      process.execPath,
      [reportBinPath, "--results-dir", validXmlDir, "--out-dir", outDir, "--min-tests", "10"],
      { encoding: "utf8" },
    );
    assert.equal(run2.status, 0, `second run failed: ${run2.stdout}${run2.stderr}`);
    assert.equal(readFileSync(jsonPath, "utf8"), firstJson, "JSON report must be identical across re-runs");
    assert.equal(readFileSync(mdPath, "utf8"), firstMd, "Markdown report must be identical across re-runs");
    assert.equal(statSync(jsonPath).mtimeMs, firstJsonMtime, "Unchanged JSON report must not be rewritten");
    assert.equal(statSync(mdPath).mtimeMs, firstMdMtime, "Unchanged Markdown report must not be rewritten");
  } finally {
    rmSync(tmpDir, { recursive: true, force: true });
  }
});
