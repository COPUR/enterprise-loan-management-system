import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");

function readRepoFile(relativePath) {
  return readFileSync(path.join(repoRoot, relativePath), "utf8");
}

function parseSemver(version) {
  const match = /^(\d+)\.(\d+)\.(\d+)$/.exec(version);
  assert.ok(match, `Expected exact org.springframework '<major>.<minor>.<patch>' version, got '${version}'`);
  return match.slice(1).map((segment) => Number.parseInt(segment, 10));
}

function isAtLeast709(parts) {
  const [major, minor, patch] = parts;
  if (major !== 7) return major > 7;
  if (minor !== 0) return minor > 0;
  return patch >= 9;
}

test("gradle/libs.versions.toml pins patched org.springframework versions (>= 7.0.9)", () => {
  const catalog = readRepoFile("gradle/libs.versions.toml");
  const match71 = catalog.match(/^spring-framework\s*=\s*"([^"]+)"/m);
  assert.ok(match71, 'Expected spring-framework = "..." under [versions] in gradle/libs.versions.toml');
  assert.ok(
    isAtLeast709(parseSemver(match71[1])),
    `Expected spring-framework pin >= 7.0.9, got ${match71[1]}`,
  );

  const match70 = catalog.match(/^spring-framework-70\s*=\s*"([^"]+)"/m);
  assert.ok(match70, 'Expected spring-framework-70 = "..." under [versions] in gradle/libs.versions.toml');
  assert.ok(
    isAtLeast709(parseSemver(match70[1])),
    `Expected spring-framework-70 pin >= 7.0.9 (GHSA-pc63-qcmh-9cmg / GHSA-j9f9-w8pj-32f8), got ${match70[1]}`,
  );
});

test("root build.gradle upgrades vulnerable 7.0.x org.springframework requests across allprojects without 7.0.8 overrides", () => {
  const rootBuild = readRepoFile("build.gradle");
  assert.match(
    rootBuild,
    /findVersion\(\s*['"]spring-framework-70['"]\s*\)/,
    "root build.gradle must read spring-framework-70 from gradle/libs.versions.toml",
  );
  assert.match(
    rootBuild,
    /allprojects\s*\{[\s\S]*configurations\.configureEach[\s\S]*resolutionStrategy\.eachDependency[\s\S]*grp\s*==\s*['"]org\.springframework['"]/,
    "root build.gradle must enforce org.springframework floor inside allprojects configurations.configureEach",
  );
  assert.doesNotMatch(
    rootBuild,
    /mavenBom\s+["']org\.springframework:spring-framework-bom:\$\{springFrameworkFloor\}["']/,
    "root build.gradle must not force Spring Framework 7.1.0 BOM into Spring Boot 4.1.0 sibling modules",
  );

  const ofInfra = readRepoFile("open-finance-context/open-finance-infrastructure/build.gradle");
  assert.doesNotMatch(
    ofInfra,
    /useVersion\s*['"]7\.0\.8['"]/,
    "open-finance-infrastructure/build.gradle must not downgrade org.springframework to vulnerable 7.0.8",
  );

  const domainConventions = readRepoFile("buildSrc/src/main/groovy/banking-domain-conventions.gradle");
  assert.doesNotMatch(
    domainConventions,
    /org\.springframework:spring-(context|tx):7\.0\.8/,
    "banking-domain-conventions.gradle must not pin org.springframework artifacts to vulnerable 7.0.8",
  );
});
