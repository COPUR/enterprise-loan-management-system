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
  assert.ok(match, `Expected exact org.apache.tomcat.embed '<major>.<minor>.<patch>' version, got '${version}'`);
  return match.slice(1).map((segment) => Number.parseInt(segment, 10));
}

function isAtLeast11025(parts) {
  const [major, minor, patch] = parts;
  if (major !== 11) return major > 11;
  if (minor !== 0) return minor > 0;
  return patch >= 25;
}

test("gradle/libs.versions.toml pins an exact patched org.apache.tomcat.embed version (>= 11.0.25)", () => {
  const catalog = readRepoFile("gradle/libs.versions.toml");
  const match = catalog.match(/^tomcat\s*=\s*"([^"]+)"/m);
  assert.ok(match, 'Expected tomcat = "..." under [versions] in gradle/libs.versions.toml');
  const parts = parseSemver(match[1]);
  assert.ok(
    isAtLeast11025(parts),
    `Expected tomcat pin >= 11.0.25 (GHSA-gcx9-497g-6cp6 / GHSA-9xv2-5v5q-p794 / GHSA-h3x4-894j-xpx5 / GHSA-f525-44xv-f2qj), got ${match[1]}`,
  );
});

test("root build.gradle enforces the catalog org.apache.tomcat.embed floor across allprojects", () => {
  const rootBuild = readRepoFile("build.gradle");
  assert.match(
    rootBuild,
    /findVersion\(\s*['"]tomcat['"]\s*\)/,
    "root build.gradle must read the tomcat version from gradle/libs.versions.toml",
  );
  assert.match(
    rootBuild,
    /allprojects\s*\{[\s\S]*ext\['tomcat\.version'\]\s*=\s*tomcatFloor/,
    "root build.gradle must set ext['tomcat.version'] = tomcatFloor in allprojects",
  );
  assert.match(
    rootBuild,
    /dependency\s+["']org\.apache\.tomcat\.embed:tomcat-embed-core:\$\{tomcatFloor\}["']/,
    "root build.gradle must constrain org.apache.tomcat.embed:tomcat-embed-core:${tomcatFloor} under io.spring.dependency-management",
  );
  assert.match(
    rootBuild,
    /allprojects\s*\{[\s\S]*configurations\.configureEach[\s\S]*resolutionStrategy\.eachDependency[\s\S]*grp\s*==\s*['"]org\.apache\.tomcat\.embed['"]/,
    "root build.gradle must enforce org.apache.tomcat.embed floor inside allprojects configurations.configureEach",
  );
});
