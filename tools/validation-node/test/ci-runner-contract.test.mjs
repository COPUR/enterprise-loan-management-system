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

test("ci.yml Gradle jobs write bounded memory settings to GRADLE_USER_HOME/gradle.properties for 3g runners", () => {
  const ciRaw = readFileSync(path.join(workflowsDir, "ci.yml"), "utf8");
  const workflow = parseYamlObject(ciRaw);
  const gradleCommandPattern =
    /\.\/gradlew\b|validate-coverage-gates\.sh|validate-schema-contract-data-model\.sh/;

  const gradleJobs = Object.entries(workflow.jobs ?? {}).filter(([, job]) =>
    (job.steps ?? []).some(
      (step) => typeof step?.run === "string" && gradleCommandPattern.test(step.run),
    ),
  );

  assert.ok(gradleJobs.length >= 7, `expected at least 7 Gradle jobs in ci.yml, found ${gradleJobs.length}`);

  for (const [jobId, job] of gradleJobs) {
    const steps = job.steps ?? [];
    const setupGradleIdx = steps.findIndex(
      (step) => typeof step?.uses === "string" && step.uses.startsWith("gradle/actions/setup-gradle@"),
    );
    const firstGradleExecIdx = steps.findIndex(
      (step) => typeof step?.run === "string" && gradleCommandPattern.test(step.run),
    );
    const boundedPropsIdx = steps.findIndex(
      (step) =>
        typeof step?.run === "string"
        && /GRADLE_USER_HOME/.test(step.run)
        && /gradle\.properties/.test(step.run),
    );

    assert.notEqual(
      setupGradleIdx,
      -1,
      `ci.yml job '${jobId}' must configure gradle/actions/setup-gradle before running Gradle`,
    );
    assert.notEqual(
      boundedPropsIdx,
      -1,
      `ci.yml job '${jobId}' must write bounded Gradle settings into $GRADLE_USER_HOME/gradle.properties`,
    );
    assert.ok(
      boundedPropsIdx > setupGradleIdx && boundedPropsIdx < firstGradleExecIdx,
      `ci.yml job '${jobId}' must write $GRADLE_USER_HOME/gradle.properties after setup-gradle and before Gradle execution`,
    );

    const stepRun = steps[boundedPropsIdx].run;
    assert.match(
      stepRun,
      /\$\{GRADLE_USER_HOME:-\$\{?HOME\}?\/\.gradle\}/,
      `ci.yml job '${jobId}' must default GRADLE_USER_HOME to \${HOME}/.gradle when unset`,
    );
    assert.match(
      stepRun,
      /org\.gradle\.jvmargs=.*-Xmx1280m -Xms256m -XX:MaxMetaspaceSize=384m/,
      `ci.yml job '${jobId}' must bound org.gradle.jvmargs to -Xmx1280m -Xms256m -XX:MaxMetaspaceSize=384m`,
    );
    assert.match(
      stepRun,
      /org\.gradle\.parallel=false/,
      `ci.yml job '${jobId}' must set org.gradle.parallel=false`,
    );
    assert.match(
      stepRun,
      /org\.gradle\.workers\.max=2/,
      `ci.yml job '${jobId}' must set org.gradle.workers.max=2`,
    );
    assert.match(
      stepRun,
      /org\.gradle\.daemon=false/,
      `ci.yml job '${jobId}' must set org.gradle.daemon=false`,
    );
  }
});

test("Gradle build scripts cap test worker memory and parallelism under CI for 3g runners", () => {
  const rootBuild = readFileSync(path.join(repoRoot, "build.gradle"), "utf8");
  assert.match(
    rootBuild,
    /environmentVariable\(['"]CI['"]\)/,
    "build.gradle must check CI via configuration-cache-safe providers.environmentVariable('CI')",
  );
  assert.match(rootBuild, /maxParallelForks\s*=\s*1/, "build.gradle must cap maxParallelForks = 1 in CI");
  assert.match(rootBuild, /maxHeapSize\s*=\s*['"]512m['"]/, "build.gradle must cap maxHeapSize = '512m' in CI");
  assert.match(rootBuild, /forkEvery\s*=\s*50/, "build.gradle must set forkEvery = 50 in CI");
  assert.match(
    rootBuild,
    /junit\.jupiter\.execution\.parallel\.enabled',\s*['"]false['"]/,
    "build.gradle must disable concurrent JUnit execution in CI",
  );

  const baseConv = readFileSync(
    path.join(repoRoot, "buildSrc/src/main/groovy/banking-base-conventions.gradle"),
    "utf8",
  );
  assert.doesNotMatch(
    baseConv,
    /^\s*maxHeapSize\s*=\s*["']2g["']/m,
    "banking-base-conventions.gradle must gate maxHeapSize on CI instead of unconditionally allocating 2g",
  );

  const testingConv = readFileSync(
    path.join(repoRoot, "buildSrc/src/main/groovy/banking-testing-conventions.gradle"),
    "utf8",
  );
  assert.match(
    testingConv,
    /maxParallelForks\s*=\s*isCi\s*\?\s*1\s*:/,
    "banking-testing-conventions.gradle must gate maxParallelForks on isCi",
  );
  assert.doesNotMatch(
    testingConv,
    /['"]-Xmx2g['"]/,
    "banking-testing-conventions.gradle must not hardcode '-Xmx2g' in jvmArgs",
  );

  const ofApp = readFileSync(
    path.join(repoRoot, "open-finance-context/open-finance-application/build.gradle"),
    "utf8",
  );
  assert.match(
    ofApp,
    /maxParallelForks\s*=\s*isCi\s*\?\s*1\s*:/,
    "open-finance-application/build.gradle must gate maxParallelForks on isCi",
  );

  const ofInfra = readFileSync(
    path.join(repoRoot, "open-finance-context/open-finance-infrastructure/build.gradle"),
    "utf8",
  );
  assert.match(
    ofInfra,
    /maxParallelForks\s*=\s*isCi\s*\?\s*1\s*:/,
    "open-finance-infrastructure/build.gradle must gate maxParallelForks on isCi",
  );
  assert.doesNotMatch(
    ofInfra,
    /['"]-Xmx[24]G['"]/,
    "open-finance-infrastructure/build.gradle must use minHeapSize/maxHeapSize gated on isCi instead of hardcoded -Xmx2G/-Xmx4G",
  );
});
