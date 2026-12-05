import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

import { parseYamlObject } from "../src/lib/yaml-utils.mjs";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");
const workflowsDir = path.join(repoRoot, ".github", "workflows");
const EXPECTED_RUNNER_EXPRESSION =
  "${{ fromJSON(vars.CI_RUNNER_LABELS || '[\"self-hosted\", \"linux\", \"copur-free\"]') }}";

function listWorkflowFiles() {
  const workflowFiles = readdirSync(workflowsDir)
    .filter((name) => /\.ya?ml$/i.test(name))
    .sort();
  assert.ok(workflowFiles.length >= 6, "expected at least 6 workflow files in .github/workflows");
  return workflowFiles;
}

test("all GitHub Actions workflow jobs avoid hardcoded ubuntu-latest and target [self-hosted, linux, copur-free] runners", () => {
  for (const fileName of listWorkflowFiles()) {
    const relPath = `.github/workflows/${fileName}`;
    const raw = readFileSync(path.join(workflowsDir, fileName), "utf8");
    const workflow = parseYamlObject(raw);

    for (const [jobId, job] of Object.entries(workflow.jobs ?? {})) {
      if (!Object.hasOwn(job, "runs-on")) continue;
      assert.notEqual(
        job["runs-on"],
        "ubuntu-latest",
        `${relPath} job '${jobId}' must not hardcode ubuntu-latest`,
      );
      const validDirect =
        Array.isArray(job["runs-on"])
        && job["runs-on"].includes("self-hosted")
        && job["runs-on"].includes("linux")
        && job["runs-on"].includes("copur-free");
      const validExpr = job["runs-on"] === EXPECTED_RUNNER_EXPRESSION;
      assert.ok(
        validDirect || validExpr,
        `${relPath} job '${jobId}' must target [self-hosted, linux, copur-free] or ${EXPECTED_RUNNER_EXPRESSION}, got ${JSON.stringify(job["runs-on"])}`,
      );
    }
  }
});

test("non-reusable GitHub Actions workflows enforce concurrency hygiene", () => {
  for (const fileName of listWorkflowFiles()) {
    const relPath = `.github/workflows/${fileName}`;
    const workflow = parseYamlObject(readFileSync(path.join(workflowsDir, fileName), "utf8"));
    const triggers = Object.keys(workflow.on ?? {});
    const isReusableOnly = triggers.length === 1 && triggers[0] === "workflow_call";
    if (isReusableOnly) continue;

    assert.ok(
      workflow.concurrency && typeof workflow.concurrency === "object",
      `${relPath} must define top-level concurrency`,
    );
    assert.match(
      String(workflow.concurrency.group ?? ""),
      /\$\{\{\s*github\.workflow\s*\}\}-\$\{\{\s*github\.ref\s*\}\}/,
      `${relPath} concurrency.group must include github.workflow and github.ref`,
    );

    const expectedCancel = fileName === "release.yml" ? false : true;
    assert.equal(
      workflow.concurrency["cancel-in-progress"],
      expectedCancel,
      `${relPath} concurrency.cancel-in-progress must be ${expectedCancel}`,
    );
  }
});

test("workflow jobs with npm ci or gradlew enable dependency caching", () => {
  for (const fileName of listWorkflowFiles()) {
    const relPath = `.github/workflows/${fileName}`;
    const workflow = parseYamlObject(readFileSync(path.join(workflowsDir, fileName), "utf8"));

    for (const [jobId, job] of Object.entries(workflow.jobs ?? {})) {
      const steps = job.steps ?? [];
      const runsNpmCi = steps.some(
        (step) => typeof step?.run === "string" && /npm ci\s+--prefix tools\/validation-node/.test(step.run),
      );
      if (runsNpmCi) {
        const setupNode = steps.find(
          (step) => typeof step?.uses === "string" && step.uses.startsWith("actions/setup-node@"),
        );
        assert.ok(setupNode, `${relPath} job '${jobId}' must use actions/setup-node`);
        assert.equal(
          setupNode.with?.cache,
          "npm",
          `${relPath} job '${jobId}' setup-node must enable cache: npm`,
        );
        assert.equal(
          setupNode.with?.["cache-dependency-path"],
          "tools/validation-node/package-lock.json",
          `${relPath} job '${jobId}' setup-node must pin cache-dependency-path`,
        );
      }

      const runsGradle = steps.some(
        (step) => typeof step?.run === "string" && /\.\/gradlew\b/.test(step.run),
      );
      if (runsGradle) {
        const hasSetupGradle = steps.some(
          (step) => typeof step?.uses === "string" && step.uses.startsWith("gradle/actions/setup-gradle@"),
        );
        assert.ok(hasSetupGradle, `${relPath} job '${jobId}' running ./gradlew must use gradle/actions/setup-gradle`);
      }
    }
  }
});

test("ci.yml oss-vulnerability-scan detects architecture for ARM64 self-hosted runners", () => {
  const ciRaw = readFileSync(path.join(workflowsDir, "ci.yml"), "utf8");
  assert.match(
    ciRaw,
    /Linux-ARM64/,
    ".github/workflows/ci.yml must support Linux-ARM64 Trivy binaries for ARM64 self-hosted runners",
  );
  assert.match(
    ciRaw,
    /uname -m/,
    ".github/workflows/ci.yml must detect runner architecture via uname -m",
  );
});
