import assert from "node:assert/strict";
import crypto from "node:crypto";
import { readdirSync, readFileSync, existsSync } from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import YAML from "yaml";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");
const workflowsDir = path.join(repoRoot, ".github", "workflows");

const EXPECTED_VISIBILITY_RUNS_ON =
  "${{ github.event.repository.private && fromJSON(vars.CI_RUNNER_LABELS || '[\"self-hosted\",\"linux\",\"copur-free\"]') || 'ubuntu-latest' }}";
const ELMS_122_LOCKED_SHA256 =
  "fe5c71ff49193b63d309c3448dda7aa04deafee9e0d2c42cbfe55014bacfbcf0";

function listWorkflowFiles() {
  return readdirSync(workflowsDir)
    .filter((name) => /\.ya?ml$/i.test(name))
    .sort();
}

test("ELMS-180: Gherkin feature exists and preserves ELMS-122 locked test intact", () => {
  const featurePath = path.join(repoRoot, "features/elms_hygiene_contracts_ci.feature");
  assert.ok(existsSync(featurePath), "Missing features/elms_hygiene_contracts_ci.feature");
  const featureText = readFileSync(featurePath, "utf8");
  assert.match(featureText, /Scenario: Build and Test passes cleanly/);
  assert.match(featureText, /Scenario: API contracts remain valid/);
  assert.match(featureText, /Scenario: ELMS-99 scope remains untouched/);

  const elms122Locked = path.join(repoRoot, "tools/validation-node/test/elms-122-hygiene-contracts-locked.test.mjs");
  const digest = crypto.createHash("sha256").update(readFileSync(elms122Locked)).digest("hex");
  assert.equal(digest, ELMS_122_LOCKED_SHA256, "ELMS-122 locked test must remain byte-for-byte unchanged");
});

test("ELMS-180: all workflow jobs use free visibility-safe runner selection (public -> ubuntu-latest, private -> self-hosted)", () => {
  const files = listWorkflowFiles();
  assert.ok(files.length >= 6, "expected at least 6 workflow files");

  for (const fileName of files) {
    const relPath = `.github/workflows/${fileName}`;
    const doc = YAML.parse(readFileSync(path.join(workflowsDir, fileName), "utf8"));
    for (const [jobId, job] of Object.entries(doc.jobs ?? {})) {
      if (!Object.hasOwn(job, "runs-on")) continue;
      assert.equal(
        job["runs-on"],
        EXPECTED_VISIBILITY_RUNS_ON,
        `${relPath} job '${jobId}' must use visibility-safe runs-on expression`,
      );
    }
  }
});

test("ELMS-180: ci.yml build-and-test bounds Gradle daemon memory and Trivy scan sets --timeout 15m without weakening gates", () => {
  const ciRaw = readFileSync(path.join(workflowsDir, "ci.yml"), "utf8");
  const doc = YAML.parse(ciRaw);

  const buildJob = doc.jobs?.["build-and-test"];
  assert.ok(buildJob, "ci.yml must define build-and-test");
  const qualityStep = (buildJob.steps ?? []).find((s) => s?.name === "Run quality gates");
  assert.ok(qualityStep && typeof qualityStep.run === "string", "Missing Run quality gates step");
  assert.match(qualityStep.run, /\.\/gradlew\s+--no-daemon\s+--max-workers=1\b/);
  assert.match(qualityStep.run, /-Xmx768m\s+-Xms128m\s+-XX:MaxMetaspaceSize=256m/);
  assert.match(qualityStep.run, /-Djunit\.jupiter\.execution\.parallel\.enabled=false/);
  assert.match(qualityStep.run, /\bcheck\b/);

  const trivyJob = doc.jobs?.["oss-vulnerability-scan"];
  assert.ok(trivyJob, "ci.yml must define oss-vulnerability-scan");
  const scanSteps = (trivyJob.steps ?? []).filter(
    (s) => typeof s?.run === "string" && s.run.includes("trivy "),
  );
  assert.ok(scanSteps.length >= 2, "expected lockfile and packaged dependency Trivy scan steps");
  for (const step of scanSteps) {
    assert.match(step.run, /--timeout\s+15m/, `Trivy step '${step.name}' must pass --timeout 15m`);
    assert.match(step.run, /--severity\s+CRITICAL/);
    assert.match(step.run, /--ignore-unfixed/);
    assert.match(step.run, /--exit-code\s+1/);
  }
});

test("ELMS-180: canonical OpenAPI 3.1 and AsyncAPI 3.0 contracts validate structurally", () => {
  const openapi = YAML.parse(
    readFileSync(path.join(repoRoot, "api-contracts/openapi/elms-core-lending-openapi.yaml"), "utf8"),
  );
  assert.ok(String(openapi.openapi).startsWith("3.1"), "OpenAPI must be 3.1.x");
  assert.ok(openapi.info?.title && openapi.info?.version, "OpenAPI info.title and info.version required");
  for (const [route, ops] of Object.entries(openapi.paths ?? {})) {
    for (const [method, spec] of Object.entries(ops)) {
      assert.ok(spec.operationId, `Missing operationId on ${method.toUpperCase()} ${route}`);
      assert.ok(spec.responses && Object.keys(spec.responses).length > 0, `Missing responses on ${method} ${route}`);
    }
  }

  const asyncapi = YAML.parse(
    readFileSync(path.join(repoRoot, "api-contracts/asyncapi/elms-domain-events-asyncapi.yaml"), "utf8"),
  );
  assert.ok(String(asyncapi.asyncapi).startsWith("3.0"), "AsyncAPI must be 3.0.x");
  assert.ok(asyncapi.info?.title && asyncapi.info?.version, "AsyncAPI info.title and info.version required");
  for (const [channelName, ch] of Object.entries(asyncapi.channels ?? {})) {
    assert.ok(ch.address, `Missing address on channel ${channelName}`);
    const msgs = Object.values(ch.messages ?? {});
    assert.ok(msgs.length > 0, `Missing messages on channel ${channelName}`);
    for (const msg of msgs) {
      assert.ok(msg.payload?.required?.length > 0, `Missing payload.required on channel ${channelName}`);
    }
  }
});
