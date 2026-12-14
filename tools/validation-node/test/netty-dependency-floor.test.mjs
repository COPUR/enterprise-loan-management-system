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

function parseNettyVersion(version) {
  const match = /^(\d+)\.(\d+)\.(\d+)\.Final$/.exec(version);
  assert.ok(match, `Expected exact io.netty '<major>.<minor>.<patch>.Final' version, got '${version}'`);
  return match.slice(1).map((segment) => Number.parseInt(segment, 10));
}

function isAtLeast4217(parts) {
  const [major, minor, patch] = parts;
  if (major !== 4) return major > 4;
  if (minor !== 2) return minor > 2;
  return patch >= 17;
}

test("gradle/libs.versions.toml pins an exact patched io.netty version (>= 4.2.17.Final)", () => {
  const catalog = readRepoFile("gradle/libs.versions.toml");
  const match = catalog.match(/^netty\s*=\s*"([^"]+)"/m);
  assert.ok(match, "Expected netty = \"...\" version pin under [versions] in gradle/libs.versions.toml");
  const parts = parseNettyVersion(match[1]);
  assert.ok(
    isAtLeast4217(parts),
    `Expected io.netty pin >= 4.2.17.Final (GHSA-c4c3-7fpv-j4q5 / GHSA-fccg-mwvh-qqg4), got ${match[1]}`,
  );
});

test("root build.gradle enforces the catalog io.netty floor across allprojects", () => {
  const rootBuild = readRepoFile("build.gradle");
  assert.match(
    rootBuild,
    /findVersion\(\s*['"]netty['"]\s*\)/,
    "root build.gradle must read the netty version from gradle/libs.versions.toml",
  );
  assert.match(
    rootBuild,
    /allprojects\s*\{[\s\S]*ext\['netty\.version'\]\s*=\s*nettyFloor/,
    "root build.gradle must set ext['netty.version'] = nettyFloor in allprojects",
  );
  assert.match(
    rootBuild,
    /mavenBom\s+["']io\.netty:netty-bom:\$\{nettyFloor\}["']/,
    "root build.gradle must import io.netty:netty-bom:${nettyFloor} under io.spring.dependency-management",
  );
  assert.match(
    rootBuild,
    /allprojects\s*\{[\s\S]*configurations\.configureEach[\s\S]*resolutionStrategy\.eachDependency[\s\S]*grp\s*==\s*['"]io\.netty['"]/,
    "root build.gradle must enforce io.netty floor inside allprojects configurations.configureEach",
  );
  assert.match(
    rootBuild,
    /netty-tcnative/,
    "io.netty floor must exclude netty-tcnative (independent 2.0.x versioning)",
  );
  assert.match(
    rootBuild,
    /netty-incubator/,
    "io.netty floor must exclude netty-incubator (independent 0.x versioning)",
  );
});
