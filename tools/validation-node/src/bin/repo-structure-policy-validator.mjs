#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import YAML from "yaml";

const DEFAULT_POLICY_REL_PATH = "governance/repo-structure-policy.yaml";

export function parseArgs(argv) {
  const options = {
    root: ".",
    policy: DEFAULT_POLICY_REL_PATH,
    format: "text",
    help: false,
  };

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === "--help" || arg === "-h") {
      options.help = true;
    } else if (arg === "--root" && argv[i + 1]) {
      options.root = argv[i + 1];
      i += 1;
    } else if (arg === "--policy" && argv[i + 1]) {
      options.policy = argv[i + 1];
      i += 1;
    } else if (arg === "--format" && argv[i + 1]) {
      options.format = argv[i + 1];
      i += 1;
    }
  }
  return options;
}

export function loadPolicy(policyPath) {
  if (!fs.existsSync(policyPath)) {
    throw new Error(`Repository structure policy manifest not found: ${policyPath}`);
  }
  const raw = fs.readFileSync(policyPath, "utf8");
  const parsed = YAML.parse(raw);
  if (!parsed || typeof parsed !== "object") {
    throw new Error(`Invalid repository structure policy YAML: ${policyPath}`);
  }
  return parsed;
}

export function validateRepoStructure({
  repoRoot,
  policyPath = path.join(repoRoot, DEFAULT_POLICY_REL_PATH),
} = {}) {
  const resolvedRoot = path.resolve(repoRoot ?? ".");
  const resolvedPolicyPath = path.isAbsolute(policyPath)
    ? policyPath
    : path.join(resolvedRoot, policyPath);

  const policy = loadPolicy(resolvedPolicyPath);
  const violations = [];

  // 1. Policy document presence
  const policyDocRel = policy.policyDocument ?? "docs/governance/REPO_STRUCTURE_POLICY.md";
  const policyDocPath = path.join(resolvedRoot, policyDocRel);
  if (!fs.existsSync(policyDocPath)) {
    violations.push(`Missing required policy document: ${policyDocRel}`);
  }

  // 2. Build allow-sets from policy
  const approvedSet = new Set();
  for (const group of Object.values(policy.approvedTopLevelDirectories ?? {})) {
    for (const dir of group ?? []) {
      approvedSet.add(dir);
    }
  }
  const legacySet = new Set(
    (policy.legacyDuplicateRegistry ?? []).map((entry) => entry.path)
  );
  const namingRegex = new RegExp(
    policy.namingRules?.topLevelDirectoryPattern ?? "^[a-z0-9]+(-[a-z0-9]+)*$"
  );
  const allowedNonKebab = new Set(
    policy.namingRules?.allowedNonKebabTopLevelDirectories ?? []
  );
  const prohibitedFileRegexes = (policy.prohibitedRootFilePatterns ?? []).map(
    (pattern) => new RegExp(pattern)
  );

  // 3. Scan top-level entries
  const entries = fs.readdirSync(resolvedRoot, { withFileTypes: true });
  let checkedDirectories = 0;

  for (const entry of entries) {
    const name = entry.name;
    if (entry.isDirectory()) {
      if (name.startsWith(".")) {
        continue;
      }
      checkedDirectories += 1;
      if (!allowedNonKebab.has(name) && !namingRegex.test(name)) {
        violations.push(
          `Top-level directory "${name}" violates kebab-case naming standard (${namingRegex.source})`
        );
      }
      if (!approvedSet.has(name) && !legacySet.has(name)) {
        violations.push(
          `Unapproved top-level directory "${name}" is not listed in approvedTopLevelDirectories or legacyDuplicateRegistry`
        );
      }
    } else if (entry.isFile()) {
      for (const regex of prohibitedFileRegexes) {
        if (regex.test(name)) {
          violations.push(
            `Prohibited root file "${name}" matched pattern ${regex.source}`
          );
        }
      }
    }
  }

  // 4. Verify CI enforcement wiring
  const ciConfig = policy.ciEnforcement;
  if (ciConfig?.workflowPath) {
    const workflowFullPath = path.join(resolvedRoot, ciConfig.workflowPath);
    if (!fs.existsSync(workflowFullPath)) {
      violations.push(`Missing CI workflow file: ${ciConfig.workflowPath}`);
    } else {
      const workflowContent = fs.readFileSync(workflowFullPath, "utf8");
      if (ciConfig.requiredJobId && !workflowContent.includes(`${ciConfig.requiredJobId}:`)) {
        violations.push(
          `CI workflow ${ciConfig.workflowPath} is missing required job "${ciConfig.requiredJobId}"`
        );
      }
      if (ciConfig.requiredCommand && !workflowContent.includes(ciConfig.requiredCommand)) {
        violations.push(
          `CI workflow ${ciConfig.workflowPath} does not invoke "${ciConfig.requiredCommand}"`
        );
      }
    }
  }

  return {
    ok: violations.length === 0,
    checkedDirectories,
    violations,
    policy,
  };
}

export function formatReport(result, format = "text") {
  if (format === "json") {
    return JSON.stringify(
      {
        ok: result.ok,
        checkedDirectories: result.checkedDirectories,
        violations: result.violations,
      },
      null,
      2
    );
  }
  if (result.ok) {
    return `PASS: Repository structure policy validated (${result.checkedDirectories} top-level directories checked, 0 violations).`;
  }
  return [
    `FAIL: Repository structure policy validation failed (${result.violations.length} violation(s)):`,
    ...result.violations.map((v) => `  - ${v}`),
  ].join("\n");
}

export function main(argv = process.argv.slice(2)) {
  const options = parseArgs(argv);
  if (options.help) {
    console.log(
      "Usage: repo-structure-policy-validator.mjs [--root <dir>] [--policy <yaml>] [--format text|json]"
    );
    return 0;
  }

  const result = validateRepoStructure({
    repoRoot: options.root,
    policyPath: options.policy,
  });
  console.log(formatReport(result, options.format));
  return result.ok ? 0 : 1;
}

const isDirectExecution =
  process.argv[1] &&
  path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url));

if (isDirectExecution) {
  process.exitCode = main();
}
