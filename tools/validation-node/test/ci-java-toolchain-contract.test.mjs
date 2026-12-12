import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

import { parseYamlObject } from "../src/lib/yaml-utils.mjs";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");

function readRepoFile(relativePath) {
  return readFileSync(path.join(repoRoot, relativePath), "utf8");
}

function countOccurrences(text, pattern) {
  return (text.match(pattern) ?? []).length;
}

test("all setup-java steps in CI workflows match the configured Java 25 LTS release", () => {
  const catalog = readRepoFile("gradle/libs.versions.toml");
  assert.match(
    catalog,
    /^java\s*=\s*"25"$/m,
    'gradle/libs.versions.toml must pin java = "25" (latest LTS)',
  );

  const rootBuild = readRepoFile("build.gradle");
  const versionMatches = [...rootBuild.matchAll(/JavaVersion\.VERSION_(\d+)/g)];
  assert.ok(versionMatches.length >= 2, "expected JavaVersion.VERSION_<N> in root build.gradle");
  const configuredReleases = new Set(versionMatches.map((match) => match[1]));
  assert.deepEqual([...configuredReleases], ["25"]);

  for (const workflowPath of [
    ".github/workflows/ci.yml",
    ".github/workflows/codeql.yml",
    ".github/workflows/release.yml",
  ]) {
    const workflow = parseYamlObject(readRepoFile(workflowPath));
    assert.equal(
      String(workflow.env?.JAVA_VERSION ?? ""),
      "25",
      `${workflowPath} must pin env.JAVA_VERSION to "25"`,
    );

    const setupJavaSteps = [];
    for (const [jobId, job] of Object.entries(workflow.jobs ?? {})) {
      for (const step of job.steps ?? []) {
        if (typeof step?.uses === "string" && step.uses.startsWith("actions/setup-java@")) {
          setupJavaSteps.push({ jobId, step });
        }
      }
    }

    assert.ok(setupJavaSteps.length > 0, `${workflowPath} should configure setup-java`);
    for (const { jobId, step } of setupJavaSteps) {
      const javaVersion = String(step.with?.["java-version"] ?? "");
      assert.ok(
        javaVersion === "25" || javaVersion === "${{ env.JAVA_VERSION }}",
        `${workflowPath} job '${jobId}' setup-java uses unexpected java-version '${javaVersion}'`,
      );
    }
  }
});

test("root and subproject Gradle builds declare Java 25 LTS toolchains for fallback-free compilation", () => {
  const settingsGradle = readRepoFile("settings.gradle");
  assert.match(
    settingsGradle,
    /id\s+['"]org\.gradle\.toolchains\.foojay-resolver-convention['"]/,
    "settings.gradle must register foojay-resolver-convention",
  );

  const rootBuild = readRepoFile("build.gradle");
  assert.equal(
    countOccurrences(rootBuild, /languageVersion\s*=\s*JavaLanguageVersion\.of\(25\)/g),
    2,
    "root build.gradle must configure JavaLanguageVersion.of(25) toolchain for both root and subprojects",
  );

  for (const gradleFile of [
    "buildSrc/src/main/groovy/banking-base-conventions.gradle",
    "amanahfi-platform/build.gradle",
    "masrufi-framework/build.gradle",
    "templates/microservice/build.gradle",
    "gradle/builds/build-native.gradle",
    "gradle/builds/temp-build.gradle",
    "services/openfinance-atm-directory-service/build.gradle",
    "services/openfinance-banking-metadata-service/build.gradle",
    "services/openfinance-business-financial-data-service/build.gradle",
    "services/openfinance-confirmation-of-payee-service/build.gradle",
    "services/openfinance-consent-authorization-service/build.gradle",
    "services/openfinance-open-products-service/build.gradle",
    "services/openfinance-personal-financial-data-service/build.gradle",
  ]) {
    const content = readRepoFile(gradleFile);
    assert.match(
      content,
      /languageVersion\s*=\s*JavaLanguageVersion\.of\(25\)/,
      `${gradleFile} must declare JavaLanguageVersion.of(25) toolchain`,
    );
  }

  assert.match(
    readRepoFile("gradle/builds/build-simple.gradle"),
    /sourceCompatibility\s*=\s*['"]25['"]/,
    "gradle/builds/build-simple.gradle must declare sourceCompatibility = '25'",
  );
  assert.match(
    readRepoFile(".java-version").trim(),
    /^25$/,
    ".java-version must pin 25",
  );
});
