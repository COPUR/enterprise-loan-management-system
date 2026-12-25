import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");

test("ELMS-118: gradle/libs.versions.toml converges to Spring Boot 4.2.1 and target dependency versions", () => {
  const toml = fs.readFileSync(path.join(REPO_ROOT, "gradle/libs.versions.toml"), "utf8");
  const expected = [
    'spring-boot = "4.2.1"',
    'spring-cloud = "2025.1.6"',
    'kafka = "4.4.0"',
    'spring-kafka = "4.2.1"',
    'flyway = "13.15.0"',
    'jackson = "2.23.1"',
    'guava = "33.8.0-jre"',
    'rest-assured = "7.0.0"',
    'gradle = "9.9.4"',
  ];
  for (const needle of expected) {
    assert.ok(toml.includes(needle), `Missing ${needle} in gradle/libs.versions.toml`);
  }
});

test("ELMS-118: root and amanahfi-platform Gradle wrappers use Gradle 9.9.4", () => {
  for (const rel of [
    "gradle/wrapper/gradle-wrapper.properties",
    "amanahfi-platform/gradle/wrapper/gradle-wrapper.properties",
  ]) {
    const props = fs.readFileSync(path.join(REPO_ROOT, rel), "utf8");
    assert.ok(props.includes("gradle-9.9.4"), `${rel} must use gradle-9.9.4`);
  }
});

test("ELMS-118: Gherkin feature and RULE-GATE-04 feature-adoption document exist", () => {
  assert.ok(
    fs.existsSync(path.join(REPO_ROOT, "docs/features/lend/adm/17_enterprise_elms_dependency_upgrades.feature"))
  );
  assert.ok(
    fs.existsSync(path.join(REPO_ROOT, "docs/audit/ELMS-118-FEATURE-ADOPTION.md"))
  );
});
