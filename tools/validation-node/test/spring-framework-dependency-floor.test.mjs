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

test("gradle/libs.versions.toml pins an exact patched org.springframework version (>= 7.0.9)", () => {
  const catalog = readRepoFile("gradle/libs.versions.toml");
  const match = catalog.match(/^spring-framework\s*=\s*"([^"]+)"/m);
  assert.ok(match, 'Expected spring-framework = "..." under [versions] in gradle/libs.versions.toml');
  const parts = parseSemver(match[1]);
  assert.ok(
    isAtLeast709(parts),
    `Expected spring-framework pin >= 7.0.9 (GHSA-pc63-qcmh-9cmg / GHSA-j9f9-w8pj-32f8), got ${match[1]}`,
  );
});

test("root build.gradle enforces the catalog org.springframework floor across allprojects without 7.0.8 overrides", () => {
  const rootBuild = readRepoFile("build.gradle");
  assert.match(
    rootBuild,
    /findVersion\(\s*['"]spring-framework['"]\s*\)/,
    "root build.gradle must read the spring-framework version from gradle/libs.versions.toml",
  );
  assert.match(
    rootBuild,
    /allprojects\s*\{[\s\S]*ext\['spring-framework\.version'\]\s*=\s*springFrameworkFloor/,
    "root build.gradle must set ext['spring-framework.version'] = springFrameworkFloor in allprojects",
  );
  assert.match(
    rootBuild,
    /mavenBom\s+["']org\.springframework:spring-framework-bom:\$\{springFrameworkFloor\}["']/,
    "root build.gradle must import org.springframework:spring-framework-bom:${springFrameworkFloor}",
  );
  assert.match(
    rootBuild,
    /allprojects\s*\{[\s\S]*configurations\.configureEach[\s\S]*resolutionStrategy\.eachDependency[\s\S]*grp\s*==\s*['"]org\.springframework['"]/,
    "root build.gradle must enforce org.springframework floor inside allprojects configurations.configureEach",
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
