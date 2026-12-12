import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");

function readRepo(relPath) {
  return fs.readFileSync(path.join(REPO_ROOT, relPath), "utf8");
}

test("buildSrc convention scripts read dependency versions from libs version catalog instead of stale pins", () => {
  const catalogConventions = [
    "buildSrc/src/main/groovy/banking-base-conventions.gradle",
    "buildSrc/src/main/groovy/banking-quality-conventions.gradle",
    "buildSrc/src/main/groovy/banking-domain-conventions.gradle",
    "buildSrc/src/main/groovy/banking-java-conventions.gradle",
    "buildSrc/src/main/groovy/banking-security-conventions.gradle",
    "buildSrc/src/main/groovy/banking-spring-conventions.gradle",
    "buildSrc/src/main/groovy/banking-testing-conventions.gradle",
  ];

  for (const rel of catalogConventions) {
    const content = readRepo(rel);
    assert.match(
      content,
      /VersionCatalogsExtension/,
      `${rel} must resolve versions from the 'libs' version catalog via VersionCatalogsExtension`
    );
  }

  const security = readRepo("buildSrc/src/main/groovy/banking-security-conventions.gradle");
  assert.doesNotMatch(security, /bcprov-jdk18on:1\.83/);
  assert.doesNotMatch(security, /bcpkix-jdk18on:1\.83/);
  assert.doesNotMatch(security, /nimbus-jose-jwt:9\.37\.3/);

  for (const rel of [
    "buildSrc/src/main/groovy/banking-spring-conventions.gradle",
    "customer-context/build.gradle",
    "loan-context/build.gradle",
    "payment-context/build.gradle",
  ]) {
    const content = readRepo(rel);
    assert.doesNotMatch(
      content,
      /spring-boot-dependencies:4\.1\.0/,
      `${rel} must not hardcode stale spring-boot-dependencies:4.1.0`
    );
  }
});

test("version catalog and root build enforce ELMS-58 BOM and CVE remediation floors", () => {
  const catalog = readRepo("gradle/libs.versions.toml");
  const testingConventions = readRepo("buildSrc/src/main/groovy/banking-testing-conventions.gradle");
  const rootBuild = readRepo("build.gradle");
  const openFinanceApp = readRepo("open-finance-context/open-finance-application/build.gradle");

  assert.doesNotMatch(catalog, /wiremock-jre8/, "libs.versions.toml must replace wiremock-jre8 with wiremock-standalone");
  assert.doesNotMatch(testingConventions, /wiremock-jre8/, "banking-testing-conventions.gradle must use wiremock-standalone");
  assert.doesNotMatch(openFinanceApp, /spring-boot-dependencies:4\.[0-9]+\.[0-9]+/, "open-finance-application must resolve BOM version from libs catalog");
  assert.match(catalog, /wiremock = "3\.9\.1"/);
  assert.match(catalog, /java-money = "1\.1"/);
  assert.match(catalog, /java-money-ri = "1\.4\.5"/);
  assert.match(catalog, /pmd = "7\.22\.0"/);
  assert.match(catalog, /log4j2 = "2\.26\.1"/);
  assert.match(catalog, /jackson = "2\.21\.8"/);
  assert.match(catalog, /jackson-annotations = "2\.21"/);
  assert.match(catalog, /commons-lang3 = "3\.21\.0"/);
  assert.match(catalog, /bouncycastle-provider = "1\.8[5-9]"/);
  assert.match(catalog, /bouncycastle-pkix = "1\.8[5-9]"/);
  assert.match(catalog, /nimbus-jose-jwt = "9\.37\.4"/);
  assert.match(catalog, /rhino = "1\.7\.14\.1"/);

  assert.match(rootBuild, /applySecurityBomAndExclusions/);
  assert.match(rootBuild, /exclude group: 'org\.mvel', module: 'mvel2'/);
  assert.match(rootBuild, /com\.fasterxml\.jackson\.datatype/);
  assert.match(rootBuild, /com\.fasterxml\.jackson\.module/);
  assert.match(rootBuild, /isNimbusBelowFloor/);
  assert.match(rootBuild, /bcprov-jdk18on/);
  assert.match(rootBuild, /bcpkix-jdk18on/);
  assert.match(rootBuild, /log4j-core/);
});
