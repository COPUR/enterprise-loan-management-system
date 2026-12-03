import test from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

import {
  evaluateReleaseGovernance,
  extractGradleVersion,
  extractPropertiesVersion,
  hasChangelogReleaseNotes,
  main,
  parseArgs,
  resolveBuildVersion,
  validateChangelogForVersion,
  validateReleaseTag,
} from "../src/bin/release-governance-validator.mjs";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");
const validatorCliPath = path.join(
  repoRoot,
  "tools/validation-node/src/bin/release-governance-validator.mjs",
);
const wrapperScriptPath = path.join(
  repoRoot,
  "tools/validation/validate-release-governance.sh",
);

function withTempRepo(files, fn) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "release-gov-test-"));
  try {
    for (const [filePath, content] of Object.entries(files)) {
      const abs = path.join(root, filePath);
      fs.mkdirSync(path.dirname(abs), { recursive: true });
      fs.writeFileSync(abs, content);
    }
    return fn(root);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
}

test("parseArgs and helpers", () => {
  const args = parseArgs([
    "ignored-positional",
    "--root",
    ".",
    "--tag",
    "v1.2.3",
    "--help",
    "--json",
  ]);
  assert.equal(args.root, ".");
  assert.equal(args.tag, "v1.2.3");
  assert.equal(args.help, true);
  assert.equal(args.json, true);

  assert.equal(validateReleaseTag("v0.0.0"), true);
  assert.equal(validateReleaseTag("v1.2.3"), true);
  assert.equal(validateReleaseTag("1.2.3"), false);
  assert.equal(validateReleaseTag("v01.2.3"), false);
  assert.equal(validateReleaseTag("v1.02.3"), false);
  assert.equal(validateReleaseTag("v1.2.03"), false);
  assert.equal(validateReleaseTag("v1.2.3-SNAPSHOT"), false);
  assert.equal(validateReleaseTag(null), false);

  assert.equal(extractGradleVersion("version = '2.0.1'"), "2.0.1");
  assert.equal(extractGradleVersion('version = "2.0.2"'), "2.0.2");
  assert.equal(extractGradleVersion("version '2.0.3'"), "2.0.3");
  assert.equal(extractGradleVersion("plugins {}"), null);
  assert.equal(extractGradleVersion(null), null);

  assert.equal(extractPropertiesVersion("version=3.1.4\n"), "3.1.4");
  assert.equal(extractPropertiesVersion("version = 3.1.5 # release\n"), "3.1.5");
  assert.equal(extractPropertiesVersion("org.gradle.daemon=false\n"), null);
  assert.equal(extractPropertiesVersion(null), null);

  assert.equal(validateChangelogForVersion("## [2.0.1]\n", "2.0.1"), true);
  assert.equal(
    validateChangelogForVersion("## 2.0.1 - 2026-03-25\n- Added gate\n", "2.0.1"),
    true,
  );
  assert.equal(validateChangelogForVersion(null, "2.0.1"), false);
  assert.equal(validateChangelogForVersion("## [2.0.1]\n", ""), false);

  assert.equal(
    hasChangelogReleaseNotes("## [2.0.1]\n- Added gate\n", "2.0.1"),
    true,
  );
  assert.equal(
    hasChangelogReleaseNotes("## [2.0.1]\n\n## [2.0.0]\n- Older\n", "2.0.1"),
    false,
  );
  assert.equal(hasChangelogReleaseNotes("## [2.0.1]\n", "2.0.1"), false);
  assert.equal(hasChangelogReleaseNotes("## [2.0.0]\n- Older\n", "2.0.1"), false);
});

test("evaluateReleaseGovernance passes for valid Groovy build.gradle release", () => {
  withTempRepo(
    {
      "build.gradle": "plugins {}\nversion = '1.2.3'\n",
      "CHANGELOG.md": "# Changelog\n\n## [1.2.3]\n- Release notes\n",
    },
    (root) => {
      const result = evaluateReleaseGovernance({
        rootDir: root,
        tagName: "v1.2.3",
      });
      assert.equal(result.expectedVersion, "1.2.3");
      assert.equal(result.gradleVersion, "1.2.3");
      assert.equal(result.versionSource, "build.gradle");
    },
  );
});

test("evaluateReleaseGovernance passes for Kotlin DSL build.gradle.kts release", () => {
  withTempRepo(
    {
      "build.gradle.kts": 'plugins {}\nversion = "2.4.0"\n',
      "CHANGELOG.md": "# Changelog\n\n## 2.4.0 - 2026-12-03\n### Added\n- Kotlin DSL support\n",
    },
    (root) => {
      const result = evaluateReleaseGovernance({
        rootDir: root,
        tagName: "v2.4.0",
      });
      assert.equal(result.expectedVersion, "2.4.0");
      assert.equal(result.gradleVersion, "2.4.0");
      assert.equal(result.versionSource, "build.gradle.kts");
    },
  );
});

test("evaluateReleaseGovernance passes with gradle.properties fallback", () => {
  withTempRepo(
    {
      "build.gradle": "plugins { id 'java' }\n",
      "gradle.properties": "group=com.bank\nversion=1.5.0\n",
      "CHANGELOG.md": "# Changelog\n\n## [1.5.0] - 2026-12-03\n- Standardized release gate\n",
    },
    (root) => {
      const resolved = resolveBuildVersion(root);
      assert.equal(resolved.versionSource, "gradle.properties");
      assert.equal(resolved.gradleVersion, "1.5.0");

      const result = evaluateReleaseGovernance({
        rootDir: root,
        tagName: "v1.5.0",
      });
      assert.equal(result.versionSource, "gradle.properties");
      assert.equal(result.gradleVersion, "1.5.0");
    },
  );
});

test("evaluateReleaseGovernance fails when tag is missing", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.2.3'\n",
      "CHANGELOG.md": "## [1.2.3]\n- Notes\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "",
          }),
        /Release tag is required/,
      );
    },
  );
});

test("evaluateReleaseGovernance fails on invalid tag", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.2.3'\n",
      "CHANGELOG.md": "## [1.2.3]\n- Notes\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "release-1.2.3",
          }),
        /invalid/,
      );
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v01.2.3",
          }),
        /invalid/,
      );
    },
  );
});

test("evaluateReleaseGovernance fails when build.gradle or CHANGELOG.md is missing", () => {
  withTempRepo(
    {
      "CHANGELOG.md": "## [1.2.3]\n- Notes\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v1.2.3",
          }),
        /build\.gradle not found/,
      );
    },
  );

  withTempRepo(
    {
      "build.gradle": "version = '1.2.3'\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v1.2.3",
          }),
        /CHANGELOG\.md not found/,
      );
    },
  );
});

test("evaluateReleaseGovernance fails when build version cannot be resolved", () => {
  withTempRepo(
    {
      "build.gradle": "plugins { id 'java' }\n",
      "gradle.properties": "org.gradle.caching=true\n",
      "CHANGELOG.md": "## [1.2.3]\n- Notes\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v1.2.3",
          }),
        /Unable to resolve version/,
      );
    },
  );
});

test("evaluateReleaseGovernance fails on version mismatch including SNAPSHOT", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.2.4'\n",
      "CHANGELOG.md": "## [1.2.3]\n- Notes\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v1.2.3",
          }),
        /Version mismatch/,
      );
    },
  );

  withTempRepo(
    {
      "build.gradle": "version = '1.2.3-SNAPSHOT'\n",
      "CHANGELOG.md": "## [1.2.3]\n- Notes\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v1.2.3",
          }),
        /Version mismatch/,
      );
    },
  );
});

test("evaluateReleaseGovernance fails when changelog entry is missing or empty", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.2.3'\n",
      "CHANGELOG.md": "## [1.2.2]\n- Older release\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v1.2.3",
          }),
        /does not contain a release heading/,
      );
    },
  );

  withTempRepo(
    {
      "build.gradle": "version = '1.2.3'\n",
      "CHANGELOG.md": "# Changelog\n\n## [1.2.3] - 2026-12-03\n\n## [1.2.2]\n- Older release\n",
    },
    (root) => {
      assert.throws(
        () =>
          evaluateReleaseGovernance({
            rootDir: root,
            tagName: "v1.2.3",
          }),
        /has no release notes/,
      );
    },
  );
});

test("main supports help, text output, JSON output, and GITHUB_REF_NAME env", () => {
  const helpLogs = [];
  const helpResult = main(["--help"], {}, { log: (line) => helpLogs.push(line) });
  assert.equal(helpResult.help, true);
  assert.match(helpLogs[0], /Usage: node release-governance-validator\.mjs/);

  withTempRepo(
    {
      "build.gradle": "version = '3.0.0'\n",
      "CHANGELOG.md": "## [3.0.0]\n- Major release\n",
    },
    (root) => {
      const textLogs = [];
      const textResult = main(
        ["--root", root],
        { GITHUB_REF_NAME: "v3.0.0" },
        { log: (line) => textLogs.push(line) },
      );
      assert.equal(textResult.expectedVersion, "3.0.0");
      assert.ok(textLogs.includes("release-governance: PASS"));
      assert.ok(textLogs.includes("source=build.gradle"));

      const jsonLogs = [];
      main(
        ["--root", root, "--tag", "v3.0.0", "--json"],
        {},
        { log: (line) => jsonLogs.push(line) },
      );
      const parsed = JSON.parse(jsonLogs[0]);
      assert.equal(parsed.status, "PASS");
      assert.equal(parsed.tagName, "v3.0.0");
      assert.equal(parsed.versionSource, "build.gradle");
    },
  );
});

test("CLI and shell wrapper execute cleanly on valid and invalid fixtures", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.0.0'\n",
      "CHANGELOG.md": "# Changelog\n\n## [1.0.0] - 2026-03-25\n- Initial baseline\n",
    },
    (root) => {
      const passRun = spawnSync(
        process.execPath,
        [validatorCliPath, "--root", root, "--tag", "v1.0.0"],
        { encoding: "utf8" },
      );
      assert.equal(passRun.status, 0, passRun.stderr);
      assert.match(passRun.stdout, /release-governance: PASS/);

      const failRun = spawnSync(
        process.execPath,
        [validatorCliPath, "--root", root, "--tag", "v2.0.0"],
        { encoding: "utf8" },
      );
      assert.equal(failRun.status, 1);
      assert.match(failRun.stderr, /release-governance: FAIL - Version mismatch/);

      const wrapperRun = spawnSync(
        "/bin/bash",
        [wrapperScriptPath, "v1.0.0", root],
        { encoding: "utf8" },
      );
      assert.equal(wrapperRun.status, 0, wrapperRun.stderr);
      assert.match(wrapperRun.stdout, /release-governance: PASS/);
    },
  );
});
