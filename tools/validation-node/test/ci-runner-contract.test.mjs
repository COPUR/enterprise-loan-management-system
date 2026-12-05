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
  "${{ fromJSON(vars.CI_RUNNER_LABELS || '[\"self-hosted\", \"copur-free\"]') }}";

test("all GitHub Actions workflow jobs avoid hardcoded ubuntu-latest and target copur-free self-hosted runners", () => {
  const workflowFiles = readdirSync(workflowsDir)
    .filter((name) => /\.ya?ml$/i.test(name))
    .sort();
  assert.ok(workflowFiles.length >= 6, "expected at least 6 workflow files in .github/workflows");

  for (const fileName of workflowFiles) {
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
        && job["runs-on"].includes("copur-free");
      const validExpr = job["runs-on"] === EXPECTED_RUNNER_EXPRESSION;
      assert.ok(
        validDirect || validExpr,
        `${relPath} job '${jobId}' must target [self-hosted, copur-free] or ${EXPECTED_RUNNER_EXPRESSION}, got ${JSON.stringify(job["runs-on"])}`,
      );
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
