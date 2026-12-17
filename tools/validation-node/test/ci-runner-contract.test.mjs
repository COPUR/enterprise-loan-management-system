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

test("root build.gradle and openfinance service builds bound forked Test JVM heap, metaspace, and forks for 3g runners", () => {
  const rootBuild = readFileSync(path.join(repoRoot, "build.gradle"), "utf8");
  assert.match(rootBuild, /maxParallelForks\s*=\s*1/, "root build.gradle must cap test maxParallelForks = 1");
  assert.match(rootBuild, /maxHeapSize\s*=\s*'(?:384|512)m'/, "root build.gradle must cap test maxHeapSize");
  assert.match(rootBuild, /-XX:MaxMetaspaceSize=(?:192|256)m/, "root build.gradle must cap test MaxMetaspaceSize");

  const servicesDir = path.join(repoRoot, "services");
  const serviceDirs = readdirSync(servicesDir).filter((name) => name.startsWith("openfinance-"));
  assert.equal(serviceDirs.length, 7, "expected 7 openfinance service directories");
  for (const svc of serviceDirs) {
    const svcBuild = readFileSync(path.join(servicesDir, svc, "build.gradle"), "utf8");
    assert.match(
      svcBuild,
      /tasks\.withType\(Test\)\.configureEach/,
      `${svc}/build.gradle must configure all Test tasks (including contractTest) with bounded memory`,
    );
    assert.match(svcBuild, /maxParallelForks\s*=\s*1/, `${svc}/build.gradle must cap maxParallelForks = 1`);
    assert.match(svcBuild, /maxHeapSize\s*=\s*'(?:384|512)m'/, `${svc}/build.gradle must cap maxHeapSize`);
    assert.match(svcBuild, /-XX:MaxMetaspaceSize=(?:192|256)m/, `${svc}/build.gradle must cap MaxMetaspaceSize`);
  }
});

test("coverage gates and service OpenAPI drift steps run single-worker Gradle (--max-workers=1) for 3g runners", () => {
  const covScript = readFileSync(path.join(repoRoot, "tools", "validation", "validate-coverage-gates.sh"), "utf8");
  assert.match(
    covScript,
    /\.\/gradlew\s+--no-daemon\s+--max-workers=1\b/,
    "validate-coverage-gates.sh must pass --max-workers=1 to avoid concurrent test worker OOM on 3g runners",
  );

  const ciRaw = readFileSync(path.join(workflowsDir, "ci.yml"), "utf8");
  const workflow = parseYamlObject(ciRaw);
  const driftJob = workflow.jobs?.["openapi-runtime-contract-services"];
  assert.ok(driftJob, "ci.yml must define openapi-runtime-contract-services");
  const driftStep = (driftJob.steps ?? []).find(
    (s) => typeof s?.run === "string" && s.run.includes("openfinance-consent-authorization-service"),
  );
  assert.ok(driftStep, "openapi-runtime-contract-services must run service contract tests");
  const gradleLines = driftStep.run
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.startsWith("./gradlew"));
  assert.equal(gradleLines.length, 7, "expected 7 ./gradlew invocations in openapi-runtime-contract-services");
  for (const line of gradleLines) {
    assert.match(line, /--max-workers=1\b/, `service drift invocation must pass --max-workers=1: ${line}`);
  }
});

test("ci.yml enforces CBDC cumulative regression gate, MVP-4 manifest, and locked grader verification", () => {
  const ciRaw = readFileSync(path.join(workflowsDir, "ci.yml"), "utf8");
  const workflow = parseYamlObject(ciRaw);
  const cbdcJob = workflow.jobs?.["cbdc-cumulative-regression"];
  assert.ok(cbdcJob, "ci.yml must define cbdc-cumulative-regression job");
  const runText = (cbdcJob.steps ?? [])
    .map((s) => s?.run ?? "")
    .join("\n");
  assert.match(
    runText,
    /amanahfi-platform\/cbdc-journeys\/regression\/MVP-4\.manifest/,
    "cbdc-cumulative-regression must verify amanahfi-platform/cbdc-journeys/regression/MVP-4.manifest",
  );
  assert.match(
    runText,
    /\(@mvp or @mvp2 or @mvp3 or @mvp4\) and @cbdc/,
    "cbdc-cumulative-regression must verify cumulative @mvp..@mvp4 tags in MVP-4.manifest",
  );
  assert.match(
    runText,
    /shasum -a 256 -c \.eval\.sha256/,
    "cbdc-cumulative-regression must verify .eval.sha256",
  );
  assert.match(
    runText,
    /:amanahfi-platform:cbdc-journeys:check/,
    "cbdc-cumulative-regression must run :amanahfi-platform:cbdc-journeys:check",
  );
  const buildAndTestNeeds = workflow.jobs?.["build-and-test"]?.needs ?? [];
  assert.ok(
    buildAndTestNeeds.includes("cbdc-cumulative-regression"),
    "build-and-test.needs must include cbdc-cumulative-regression",
  );
  assert.match(
    runText,
    /-Xmx768m\s+-Xms128m\s+-XX:MaxMetaspaceSize=256m/,
    "cbdc-cumulative-regression must cap single-use daemon heap at -Xmx768m -XX:MaxMetaspaceSize=256m for 3g runners",
  );

  const cbdcBuild = readFileSync(path.join(repoRoot, "amanahfi-platform", "cbdc-journeys", "build.gradle"), "utf8");
  assert.match(
    cbdcBuild,
    /junit\.jupiter\.execution\.parallel\.enabled',\s*'false'/,
    "cbdc-journeys/build.gradle must disable concurrent Spring test execution to prevent multi-context heap spikes",
  );
  assert.match(
    cbdcBuild,
    /maxHeapSize\s*=\s*'448m'/,
    "cbdc-journeys/build.gradle must cap forked CI test worker heap to 448m",
  );

  const covScript = readFileSync(path.join(repoRoot, "tools", "validation", "validate-coverage-gates.sh"), "utf8");
  assert.match(
    covScript,
    /-Xmx768m\s+-Xms128m\s+-XX:MaxMetaspaceSize=256m/,
    "validate-coverage-gates.sh must cap single-use daemon heap at -Xmx768m for 3g runners",
  );
  assert.match(
    covScript,
    /-Djunit\.jupiter\.execution\.parallel\.enabled=false/,
    "validate-coverage-gates.sh must run coverage gate tests serially (-Djunit.jupiter.execution.parallel.enabled=false)",
  );
});

test("buildSrc conventions and open-finance-context modules do not override 3g runner test fork or heap caps", () => {
  const checkedFiles = [
    "buildSrc/src/main/groovy/banking-base-conventions.gradle",
    "buildSrc/src/main/groovy/banking-testing-conventions.gradle",
    "open-finance-context/open-finance-application/build.gradle",
    "open-finance-context/open-finance-infrastructure/build.gradle",
  ];

  for (const rel of checkedFiles) {
    const content = readFileSync(path.join(repoRoot, rel), "utf8");
    assert.doesNotMatch(
      content,
      /maxParallelForks\s*=\s*.*availableProcessors/,
      `${rel} must not scale maxParallelForks by host availableProcessors() on 3g runners`,
    );
    assert.doesNotMatch(
      content,
      /(?:maxHeapSize\s*=\s*['"]2[gG]['"]|-Xmx2[gG])/,
      `${rel} must not set a 2g unit-test worker heap on 3g runners`,
    );
    assert.doesNotMatch(
      content,
      /(?:minHeapSize\s*=\s*['"]512m['"]|-Xms(?:512m|1[gG]))/,
      `${rel} must not pre-commit 512m-1g unit-test worker heap on 3g runners`,
    );
  }

  const testingConv = readFileSync(
    path.join(repoRoot, "buildSrc/src/main/groovy/banking-testing-conventions.gradle"),
    "utf8",
  );
  assert.match(testingConv, /maxParallelForks\s*=\s*1/, "banking-testing-conventions.gradle must cap maxParallelForks = 1");
  assert.match(testingConv, /-Xmx512m/, "banking-testing-conventions.gradle must cap test -Xmx512m");
});
