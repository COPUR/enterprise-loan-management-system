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
  if (typeof buildGradleContent !== "string") {
    return null;
  }
  const match = buildGradleContent.match(
    /^\s*version\s*(?:=\s*|\s+)['"]([^'"]+)['"]/m,
  );
  return match ? match[1].trim() : null;
}

export function extractPropertiesVersion(propertiesContent) {
  if (typeof propertiesContent !== "string") {
    return null;
  }
  const match = propertiesContent.match(/^\s*version\s*=\s*([^\s#]+)/m);
  return match ? match[1].trim() : null;
}

export function validateReleaseTag(tag) {
  return (
    typeof tag === "string" &&
    /^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/.test(tag)
  );
}

export function validateChangelogForVersion(changelogContent, version) {
  if (typeof changelogContent !== "string" || !version) {
    return false;
  }
  const escapedVersion = version.replace(/\./g, "\\.");
  const bracketed = new RegExp(`^##\\s+\\[${escapedVersion}\\](?:\\s|$)`, "m");
  const plain = new RegExp(`^##\\s+${escapedVersion}(?:\\s|$)`, "m");
  return bracketed.test(changelogContent) || plain.test(changelogContent);
}

export function hasChangelogReleaseNotes(changelogContent, version) {
  if (!validateChangelogForVersion(changelogContent, version)) {
    return false;
  }
  const escapedVersion = version.replace(/\./g, "\\.");
  const headingPattern = new RegExp(
    `^##\\s+(?:\\[${escapedVersion}\\]|${escapedVersion})(?:\\s|$)`,
    "m",
  );
  const lines = changelogContent.split(/\r?\n/);
  const startIndex = lines.findIndex((line) => headingPattern.test(line));
  if (startIndex === -1) {
    return false;
  }
  for (let i = startIndex + 1; i < lines.length; i += 1) {
    if (/^##\s+/.test(lines[i])) {
      break;
    }
    if (lines[i].trim().length > 0) {
      return true;
    }
  }
  return false;
}

export function resolveBuildVersion(rootDir) {
  const candidates = ["build.gradle", "build.gradle.kts"];
  const existingBuildFile = candidates.find((file) =>
    fs.existsSync(path.join(rootDir, file)),
  );

  if (!existingBuildFile) {
    throw new Error(
      `build.gradle not found: ${path.join(rootDir, "build.gradle")}`,
    );
  }

  const buildContent = fs.readFileSync(
    path.join(rootDir, existingBuildFile),
    "utf8",
  );
  const inlineVersion = extractGradleVersion(buildContent);
  if (inlineVersion) {
    return {
      gradleVersion: inlineVersion,
      versionSource: existingBuildFile,
    };
  }

  const propertiesPath = path.join(rootDir, "gradle.properties");
  if (fs.existsSync(propertiesPath)) {
    const propsVersion = extractPropertiesVersion(
      fs.readFileSync(propertiesPath, "utf8"),
    );
    if (propsVersion) {
      return {
        gradleVersion: propsVersion,
        versionSource: "gradle.properties",
      };
    }
  }

  throw new Error(
    `Unable to resolve version from ${existingBuildFile}. Expected: version = '<semver>'.`,
  );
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
  const { gradleVersion, versionSource } = resolveBuildVersion(rootDir);
  const changelogPath = path.join(rootDir, "CHANGELOG.md");

  if (!fs.existsSync(changelogPath)) {
    throw new Error(`CHANGELOG.md not found: ${changelogPath}`);
  }

  const changelogContent = fs.readFileSync(changelogPath, "utf8");

  if (gradleVersion !== expectedVersion) {
    throw new Error(
      `Version mismatch. Tag=${expectedVersion}, ${versionSource}=${gradleVersion}.`,
    );
  }

  if (!validateChangelogForVersion(changelogContent, expectedVersion)) {
    throw new Error(
      `CHANGELOG.md does not contain a release heading for version ${expectedVersion}.`,
    );
  }

  if (!hasChangelogReleaseNotes(changelogContent, expectedVersion)) {
    throw new Error(
      `CHANGELOG.md section for version ${expectedVersion} has no release notes.`,
    );
  }

  return {
    tagName,
    expectedVersion,
    gradleVersion,
    versionSource,
    changelogPath: path.relative(process.cwd(), changelogPath),
  };
}

export function main(argv = process.argv.slice(2), env = process.env, io = console) {
  const args = parseArgs(argv);
  if (args.help) {
    io.log(
      "Usage: node release-governance-validator.mjs [--root <repoRoot>] [--tag <vX.Y.Z>] [--json]",
    );
    return { help: true };
  }

  const rootDir = path.resolve(args.root || ".");
  const tagName = args.tag || env.GITHUB_REF_NAME || "";
  const result = evaluateReleaseGovernance({ rootDir, tagName });

  if (args.json) {
    io.log(JSON.stringify({ status: "PASS", ...result }));
  } else {
    io.log("release-governance: PASS");
    io.log(`tag=${result.tagName}`);
    io.log(`version=${result.expectedVersion}`);
    io.log(`source=${result.versionSource}`);
    io.log(`changelog=${result.changelogPath}`);
  }

  return result;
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
