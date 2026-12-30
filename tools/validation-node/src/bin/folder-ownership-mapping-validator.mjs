#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import YAML from "yaml";

export const DEFAULT_MANIFEST_REL_PATH = "governance/folder-ownership-mapping.yaml";
export const DEFAULT_OWNERSHIP_DOC_REL_PATH = "docs/architecture/MODULE_OWNERSHIP_MAP.md";
export const DEFAULT_CODEOWNERS_REL_PATH = ".github/CODEOWNERS";

const IGNORED_RUNTIME_TOP_LEVEL_DIRECTORIES = new Set([
  ".git",
  ".gradle",
  ".idea",
  ".vscode",
  "build",
  "node_modules",
  "out",
  "target",
]);

export function parseArgs(argv) {
  const options = {
    root: ".",
    manifest: DEFAULT_MANIFEST_REL_PATH,
    format: "text",
    output: "",
    help: false,
  };

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === "--help" || arg === "-h") {
      options.help = true;
    } else if (arg === "--root" && argv[i + 1]) {
      options.root = argv[i + 1];
      i += 1;
    } else if (arg === "--manifest" && argv[i + 1]) {
      options.manifest = argv[i + 1];
      i += 1;
    } else if (arg === "--format" && argv[i + 1]) {
      options.format = argv[i + 1];
      i += 1;
    } else if (arg === "--output" && argv[i + 1]) {
      options.output = argv[i + 1];
      i += 1;
    }
  }
  return options;
}

export function normalizeDirPath(rawPath) {
  return String(rawPath ?? "")
    .trim()
    .replaceAll("\\", "/")
    .replace(/^\/+|\/+$/g, "");
}

export function loadManifest(manifestPath) {
  if (!fs.existsSync(manifestPath)) {
    throw new Error(`Folder ownership mapping manifest not found: ${manifestPath}`);
  }
  const raw = fs.readFileSync(manifestPath, "utf8");
  const parsed = YAML.parse(raw);
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new Error(`Invalid folder ownership mapping YAML object: ${manifestPath}`);
  }
  return parsed;
}

export function parseCodeownersRules(codeownersContent) {
  const rules = new Map();
  for (const rawLine of String(codeownersContent ?? "").split(/\r?\n/)) {
    const trimmed = rawLine.trim();
    if (!trimmed || trimmed.startsWith("#")) {
      continue;
    }
    const parts = trimmed.split(/\s+/);
    if (parts.length < 2) {
      continue;
    }
    const pattern = parts[0];
    const owners = parts.slice(1).filter((token) => token.startsWith("@"));
    if (owners.length > 0) {
      rules.set(pattern, owners);
    }
  }
  return rules;
}

export function walkRelativeFiles(rootDir, relDir) {
  const absDir = path.join(rootDir, relDir);
  if (!fs.existsSync(absDir) || !fs.statSync(absDir).isDirectory()) {
    return [];
  }
  const collected = [];
  const stack = [absDir];
  while (stack.length > 0) {
    const current = stack.pop();
    const entries = fs.readdirSync(current, { withFileTypes: true });
    for (const entry of entries) {
      const fullPath = path.join(current, entry.name);
      if (entry.isDirectory()) {
        if (entry.name === "build" || entry.name === "node_modules" || entry.name === ".gradle") {
          continue;
        }
        stack.push(fullPath);
      } else if (entry.isFile()) {
        collected.push(path.relative(rootDir, fullPath).replaceAll("\\", "/"));
      }
    }
  }
  return collected.sort();
}

function validateNonEmptyString(value, fieldName, entryLabel, violations) {
  if (typeof value !== "string" || value.trim().length === 0) {
    violations.push(`${entryLabel}: missing required non-empty '${fieldName}'`);
    return false;
  }
  return true;
}

export function validateFolderOwnershipMapping({
  repoRoot = ".",
  manifestPath,
} = {}) {
  const resolvedRoot = path.resolve(repoRoot);
  const resolvedManifestPath = manifestPath
    ? (path.isAbsolute(manifestPath) ? manifestPath : path.join(resolvedRoot, manifestPath))
    : path.join(resolvedRoot, DEFAULT_MANIFEST_REL_PATH);

  const violations = [];
  let manifest;
  try {
    manifest = loadManifest(resolvedManifestPath);
  } catch (error) {
    return {
      ok: false,
      checkedTopLevelDirectories: 0,
      canonicalCount: 0,
      duplicateLegacyCount: 0,
      violations: [error.message],
    };
  }

  validateNonEmptyString(manifest.schemaVersion, "schemaVersion", "manifest", violations);
  validateNonEmptyString(manifest.card, "card", "manifest", violations);
  validateNonEmptyString(manifest.story, "story", "manifest", violations);

  const ownershipDocRel = manifest.ownershipDocument ?? DEFAULT_OWNERSHIP_DOC_REL_PATH;
  const codeownersRel = manifest.codeownersPath ?? DEFAULT_CODEOWNERS_REL_PATH;
  const ownershipDocAbs = path.join(resolvedRoot, ownershipDocRel);
  const codeownersAbs = path.join(resolvedRoot, codeownersRel);

  let ownershipDocText = "";
  if (!fs.existsSync(ownershipDocAbs)) {
    violations.push(`Missing required ownership document: ${ownershipDocRel}`);
  } else {
    ownershipDocText = fs.readFileSync(ownershipDocAbs, "utf8");
  }

  let codeownersRules = new Map();
  if (!fs.existsSync(codeownersAbs)) {
    violations.push(`Missing required CODEOWNERS file: ${codeownersRel}`);
  } else {
    codeownersRules = parseCodeownersRules(fs.readFileSync(codeownersAbs, "utf8"));
  }

  const canonicalList = Array.isArray(manifest.canonicalDirectories)
    ? manifest.canonicalDirectories
    : [];
  const legacyList = Array.isArray(manifest.duplicateAndLegacyMappings)
    ? manifest.duplicateAndLegacyMappings
    : [];

  if (canonicalList.length === 0) {
    violations.push("manifest: 'canonicalDirectories' must be a non-empty array");
  }
  if (legacyList.length === 0) {
    violations.push("manifest: 'duplicateAndLegacyMappings' must be a non-empty array");
  }

  const canonicalPaths = new Set();
  const allMappedPaths = new Set();

  for (const entry of legacyList) {
    const dirPath = normalizeDirPath(entry?.path);
    if (dirPath && entry?.canonicalRole === "primary") {
      canonicalPaths.add(dirPath);
    }
  }

  for (const [idx, entry] of canonicalList.entries()) {
    const dirPath = normalizeDirPath(entry?.path);
    const label = `canonicalDirectories[${idx}] (${dirPath || "empty"})`;
    if (!validateNonEmptyString(dirPath, "path", label, violations)) {
      continue;
    }
    if (dirPath.includes("/") || dirPath.includes("..")) {
      violations.push(`${label}: top-level directory path must be a single directory name`);
      continue;
    }
    if (allMappedPaths.has(dirPath)) {
      violations.push(`${label}: duplicate folder ownership registration for '${dirPath}'`);
    }
    canonicalPaths.add(dirPath);
    allMappedPaths.add(dirPath);

    validateNonEmptyString(entry.category, "category", label, violations);
    validateNonEmptyString(entry.owningStream, "owningStream", label, violations);
    validateNonEmptyString(entry.supportingOwner, "supportingOwner", label, violations);
    validateNonEmptyString(entry.policy, "policy", label, violations);

    const expectedRule = entry.codeownersRule ?? `/${dirPath}/`;
    if (codeownersRules.size > 0 && !codeownersRules.has(expectedRule)) {
      violations.push(`${label}: missing explicit CODEOWNERS entry '${expectedRule}'`);
    }
    if (ownershipDocText && !ownershipDocText.includes(`\`${dirPath}/\``)) {
      violations.push(`${label}: '${dirPath}/' is not documented in ${ownershipDocRel}`);
    }
    const dirAbs = path.join(resolvedRoot, dirPath);
    if (!fs.existsSync(dirAbs) || !fs.statSync(dirAbs).isDirectory()) {
      violations.push(`${label}: canonical directory '${dirPath}' does not exist on disk`);
    }
  }

  for (const [idx, entry] of legacyList.entries()) {
    const dirPath = normalizeDirPath(entry?.path);
    const label = `duplicateAndLegacyMappings[${idx}] (${dirPath || "empty"})`;
    if (!validateNonEmptyString(dirPath, "path", label, violations)) {
      continue;
    }
    if (dirPath.includes("/") || dirPath.includes("..")) {
      violations.push(`${label}: top-level directory path must be a single directory name`);
      continue;
    }
    if (allMappedPaths.has(dirPath)) {
      violations.push(`${label}: duplicate folder ownership registration for '${dirPath}'`);
    }
    allMappedPaths.add(dirPath);

    validateNonEmptyString(entry.classification, "classification", label, violations);
    validateNonEmptyString(entry.owningStream, "owningStream", label, violations);
    validateNonEmptyString(entry.supportingOwner, "supportingOwner", label, violations);
    validateNonEmptyString(entry.disposition, "disposition", label, violations);
    const hasTarget = validateNonEmptyString(entry.canonicalTarget, "canonicalTarget", label, violations);

    if (hasTarget) {
      const isPrimaryPair = entry.canonicalRole === "primary";
      const targets = String(entry.canonicalTarget)
        .split(",")
        .map((token) => normalizeDirPath(token))
        .filter(Boolean);
      if (targets.length === 0) {
        violations.push(`${label}: canonicalTarget resolved to 0 targets`);
      }
      for (const target of targets) {
        if (!canonicalPaths.has(target)) {
          violations.push(
            `${label}: canonicalTarget '${target}' does not reference an active entry in canonicalDirectories`,
          );
        }
        if (target === dirPath && !isPrimaryPair) {
          violations.push(`${label}: canonicalTarget '${target}' cannot self-reference '${dirPath}'`);
        }
      }
    }

    const expectedRule = entry.codeownersRule ?? `/${dirPath}/`;
    if (codeownersRules.size > 0 && !codeownersRules.has(expectedRule)) {
      violations.push(`${label}: missing explicit CODEOWNERS entry '${expectedRule}'`);
    }
    if (ownershipDocText && !ownershipDocText.includes(`\`${dirPath}/\``)) {
      violations.push(`${label}: '${dirPath}/' is not documented in ${ownershipDocRel}`);
    }

    const dirAbs = path.join(resolvedRoot, dirPath);
    if (!fs.existsSync(dirAbs) || !fs.statSync(dirAbs).isDirectory()) {
      violations.push(`${label}: mapped legacy/duplicate directory '${dirPath}' does not exist on disk`);
    } else if (Array.isArray(entry.allowResidualFiles)) {
      const allowedSet = new Set(entry.allowResidualFiles.map((item) => String(item).replaceAll("\\", "/")));
      const actualFiles = walkRelativeFiles(resolvedRoot, dirPath);
      const unexpected = actualFiles.filter((relFile) => !allowedSet.has(relFile));
      if (unexpected.length > 0) {
        violations.push(
          `${label}: unexpected residual files in '${dirPath}': ${unexpected.join(", ")}`,
        );
      }
    }
  }

  // Scan top-level directories on disk and ensure 100% ownership coverage (zero unmapped folders)
  const diskEntries = fs.readdirSync(resolvedRoot, { withFileTypes: true })
    .filter((entry) => entry.isDirectory() && !IGNORED_RUNTIME_TOP_LEVEL_DIRECTORIES.has(entry.name))
    .map((entry) => entry.name)
    .sort();

  for (const diskDir of diskEntries) {
    if (!allMappedPaths.has(diskDir)) {
      violations.push(
        `Unmapped top-level directory '${diskDir}' is missing from ${path.relative(resolvedRoot, resolvedManifestPath) || DEFAULT_MANIFEST_REL_PATH}`,
      );
    }
  }

  return {
    ok: violations.length === 0,
    checkedTopLevelDirectories: diskEntries.length,
    canonicalCount: canonicalPaths.size,
    duplicateLegacyCount: legacyList.length,
    violations,
  };
}

export function formatOwnershipReport(result, format = "text") {
  if (format === "json") {
    return `${JSON.stringify(
      {
        ok: result.ok,
        checkedTopLevelDirectories: result.checkedTopLevelDirectories,
        canonicalCount: result.canonicalCount,
        duplicateLegacyCount: result.duplicateLegacyCount,
        violations: result.violations,
      },
      null,
      2,
    )}\n`;
  }
  if (result.ok) {
    return `PASS: Folder ownership mapping validated (${result.checkedTopLevelDirectories} top-level directories checked, ${result.canonicalCount} canonical, ${result.duplicateLegacyCount} duplicate/legacy resolved, 0 violations).`;
  }
  return [
    `FAIL: Folder ownership mapping validation failed (${result.violations.length} violation(s)):`,
    ...result.violations.map((item) => `  - ${item}`),
  ].join("\n");
}

export function writeReportAtomically(outputPath, content) {
  const resolvedOut = path.resolve(outputPath);
  const parentDir = path.dirname(resolvedOut);
  fs.mkdirSync(parentDir, { recursive: true });
  if (fs.existsSync(resolvedOut)) {
    const current = fs.readFileSync(resolvedOut, "utf8");
    if (current === content) {
      return { written: false, path: resolvedOut };
    }
  }
  const tmpPath = `${resolvedOut}.tmp-${process.pid}`;
  fs.writeFileSync(tmpPath, content, "utf8");
  fs.renameSync(tmpPath, resolvedOut);
  return { written: true, path: resolvedOut };
}

export function main(argv = process.argv.slice(2), io = console) {
  const options = parseArgs(argv);
  if (options.help) {
    io.log(
      "Usage: folder-ownership-mapping-validator.mjs [--root <dir>] [--manifest <yaml>] [--format text|json] [--output <file>]",
    );
    return 0;
  }

  const result = validateFolderOwnershipMapping({
    repoRoot: options.root,
    manifestPath: options.manifest,
  });
  const formatted = formatOwnershipReport(result, options.format);

  if (!result.ok) {
    io.error(formatted.trimEnd());
    return 1;
  }

  if (options.output) {
    const payload = options.format === "json"
      ? formatted
      : formatOwnershipReport(result, "json");
    writeReportAtomically(options.output, payload);
  }

  io.log(formatted.trimEnd());
  return 0;
}

/* c8 ignore next 6 */
const isDirectExecution =
  process.argv[1]
  && path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url));
if (isDirectExecution) {
  process.exitCode = main();
}
