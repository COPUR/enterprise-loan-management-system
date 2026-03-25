#!/usr/bin/env node

import fs from "node:fs";
import path from "node:path";
import process from "node:process";
import { fileURLToPath } from "node:url";

export function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i += 1) {
    const token = argv[i];
    if (!token.startsWith("--")) {
      continue;
    }
    const key = token.slice(2);
    const next = argv[i + 1];
    if (!next || next.startsWith("--")) {
      args[key] = true;
    } else {
      args[key] = next;
      i += 1;
    }
  }
  return args;
}

export function extractGradleVersion(buildGradleContent) {
  const match = buildGradleContent.match(
    /^\s*version\s*=\s*['"]([^'"]+)['"]/m,
  );
  return match ? match[1] : null;
}

export function validateReleaseTag(tag) {
  return /^v\d+\.\d+\.\d+$/.test(tag);
}

export function validateChangelogForVersion(changelogContent, version) {
  const escapedVersion = version.replace(/\./g, "\\.");
  const bracketed = new RegExp(`^##\\s+\\[${escapedVersion}\\](?:\\s|$)`, "m");
  const plain = new RegExp(`^##\\s+${escapedVersion}(?:\\s|$)`, "m");
  return bracketed.test(changelogContent) || plain.test(changelogContent);
}

export function evaluateReleaseGovernance({ rootDir, tagName }) {
  if (!tagName) {
    throw new Error(
      "Release tag is required. Pass --tag or set GITHUB_REF_NAME in environment.",
    );
  }
  if (!validateReleaseTag(tagName)) {
    throw new Error(
      `Release tag '${tagName}' is invalid. Expected format: v<major>.<minor>.<patch>.`,
    );
  }

  const expectedVersion = tagName.slice(1);
  const buildGradlePath = path.join(rootDir, "build.gradle");
  const changelogPath = path.join(rootDir, "CHANGELOG.md");

  if (!fs.existsSync(buildGradlePath)) {
    throw new Error(`build.gradle not found: ${buildGradlePath}`);
  }
  if (!fs.existsSync(changelogPath)) {
    throw new Error(`CHANGELOG.md not found: ${changelogPath}`);
  }

  const buildGradleContent = fs.readFileSync(buildGradlePath, "utf8");
  const changelogContent = fs.readFileSync(changelogPath, "utf8");

  const gradleVersion = extractGradleVersion(buildGradleContent);
  if (!gradleVersion) {
    throw new Error(
      "Unable to resolve version from build.gradle. Expected: version = '<semver>'.",
    );
  }

  if (gradleVersion !== expectedVersion) {
    throw new Error(
      `Version mismatch. Tag=${expectedVersion}, build.gradle=${gradleVersion}.`,
    );
  }

  if (!validateChangelogForVersion(changelogContent, expectedVersion)) {
    throw new Error(
      `CHANGELOG.md does not contain a release heading for version ${expectedVersion}.`,
    );
  }

  return {
    tagName,
    expectedVersion,
    gradleVersion,
    changelogPath: path.relative(process.cwd(), changelogPath),
  };
}

export function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    console.log(
      "Usage: node release-governance-validator.mjs [--root <repoRoot>] [--tag <vX.Y.Z>]",
    );
    process.exit(0);
  }

  const rootDir = path.resolve(args.root || ".");
  const tagName = args.tag || process.env.GITHUB_REF_NAME || "";
  const result = evaluateReleaseGovernance({ rootDir, tagName });

  console.log("release-governance: PASS");
  console.log(`tag=${result.tagName}`);
  console.log(`version=${result.expectedVersion}`);
  console.log(`changelog=${result.changelogPath}`);
}

const isDirectExecution =
  process.argv[1] &&
  path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url));

if (isDirectExecution) {
  try {
    main();
  } catch (error) {
    console.error(`release-governance: FAIL - ${error.message}`);
    process.exit(1);
  }
}
