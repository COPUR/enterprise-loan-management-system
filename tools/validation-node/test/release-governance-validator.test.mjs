import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

import {
  evaluateReleaseGovernance,
  extractGradleVersion,
  parseArgs,
  validateChangelogForVersion,
  validateReleaseTag,
} from "../src/bin/release-governance-validator.mjs";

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
  const args = parseArgs(["--root", ".", "--tag", "v1.2.3", "--help"]);
  assert.equal(args.root, ".");
  assert.equal(args.tag, "v1.2.3");
  assert.equal(args.help, true);

  assert.equal(validateReleaseTag("v1.2.3"), true);
  assert.equal(validateReleaseTag("1.2.3"), false);
  assert.equal(extractGradleVersion("version = '2.0.1'"), "2.0.1");
  assert.equal(validateChangelogForVersion("## [2.0.1]\n", "2.0.1"), true);
});

test("evaluateReleaseGovernance passes for valid release", () => {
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
    },
  );
});

test("evaluateReleaseGovernance fails on invalid tag", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.2.3'\n",
      "CHANGELOG.md": "## [1.2.3]\n",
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
    },
  );
});

test("evaluateReleaseGovernance fails on version mismatch", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.2.4'\n",
      "CHANGELOG.md": "## [1.2.3]\n",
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

test("evaluateReleaseGovernance fails when changelog entry is missing", () => {
  withTempRepo(
    {
      "build.gradle": "version = '1.2.3'\n",
      "CHANGELOG.md": "## [1.2.2]\n",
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
});
