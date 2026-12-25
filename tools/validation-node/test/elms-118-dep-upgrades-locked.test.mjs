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
    'springdoc-openapi = "3.3.1"',
    'jackson = "2.23.1"',
    'guava = "33.8.0-jre"',
    'rest-assured = "7.0.0"',
    'gradle = "9.9.4"',
  ];
  for (const needle of expected) {
    assert.ok(toml.includes(needle), `Missing ${needle} in gradle/libs.versions.toml`);
  }
});

test("ELMS-118: all module build files and conventions converge to Spring Boot 4.2.1 with zero 4.1.0/4.2.0 leftovers", () => {
  const filesToCheck = [
    "loan-context/build.gradle",
    "payment-context/build.gradle",
    "customer-context/build.gradle",
    "buildSrc/build.gradle",
    "buildSrc/src/main/groovy/banking-spring-conventions.gradle",
    "buildSrc/src/main/groovy/banking-testing-conventions.gradle",
    "amanahfi-platform/settings.gradle",
    "shared-infrastructure/build.gradle",
    "masrufi-framework/build.gradle",
    "open-finance-context/open-finance-application/build.gradle",
    "open-finance-context/open-finance-infrastructure/build.gradle",
    "services/openfinance-atm-directory-service/build.gradle",
    "services/openfinance-banking-metadata-service/build.gradle",
    "services/openfinance-business-financial-data-service/build.gradle",
    "services/openfinance-confirmation-of-payee-service/build.gradle",
    "services/openfinance-consent-authorization-service/build.gradle",
    "services/openfinance-open-products-service/build.gradle",
    "services/openfinance-personal-financial-data-service/build.gradle",
  ];
  const staleBoot = /org\.springframework\.boot(?::[a-z0-9-]+)?['"]?\s*(?:version\s*)?['"]?:?4\.[12]\.0|springBootVersion\s*=\s*['"]4\.[12]\.0['"]/;
  for (const rel of filesToCheck) {
    const content = fs.readFileSync(path.join(REPO_ROOT, rel), "utf8");
    assert.ok(content.includes("4.2.1"), `${rel} must declare Spring Boot 4.2.1`);
    assert.ok(!staleBoot.test(content), `${rel} must not contain stale Spring Boot 4.1.0/4.2.0`);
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

test("ELMS-136: all module build files and native/simple builds converge org.springdoc to 3.3.1 (zero 3.2.1/3.0.3 pins)", () => {
  const springdocFiles = [
    "shared-infrastructure/build.gradle",
    "payment-context/payment-infrastructure/build.gradle",
    "masrufi-framework/build.gradle",
    "open-finance-context/open-finance-infrastructure/build.gradle",
    "gradle/builds/build-native.gradle",
    "gradle/builds/build-simple.gradle",
  ];
  for (const rel of springdocFiles) {
    const content = fs.readFileSync(path.join(REPO_ROOT, rel), "utf8");
    assert.ok(!/springdoc[^\n]*3\.[02]\.[13]/.test(content), `${rel} must not pin stale springdoc 3.2.1/3.0.3`);
    assert.ok(content.includes("3.3.1"), `${rel} must resolve springdoc 3.3.1`);
  }
});
