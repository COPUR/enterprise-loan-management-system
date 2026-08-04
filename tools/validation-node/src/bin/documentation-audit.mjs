#!/usr/bin/env node

import fs from "node:fs";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const REPOSITORY_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../../../..");
export const DEFAULT_BASELINE_PATH = path.join(
  REPOSITORY_ROOT,
  "governance/documentation/current-baseline.json",
);

function stripCodeFences(markdown) {
  return markdown.replace(/```[\s\S]*?```/g, "");
}

export function extractMarkdownTargets(markdown) {
  const targets = [];
  const source = stripCodeFences(markdown);
  const inlineLink = /!?\[[^\]]*\]\((<[^>]+>|[^)\s]+)(?:\s+["'][^"']*["'])?\)/g;
  for (const match of source.matchAll(inlineLink)) {
    targets.push(match[1].replace(/^<|>$/g, ""));
  }
  return targets;
}

export function extractPlantUmlTargets(source) {
  const targets = [];
  for (const line of source.split(/\r?\n/)) {
    const match = line.match(/^\s*!include(?:_once|_many)?\s+([^\s']+)/);
    if (!match) continue;
    const target = match[1].replace(/^"|"$/g, "");
    if (!target.startsWith("http") && !/^<.*>$/.test(target)) targets.push(target);
  }
  return targets;
}

export function resolveLocalTarget(repositoryRoot, sourceFile, rawTarget) {
  if (/^(?:https?:|mailto:|tel:|data:|app:)/i.test(rawTarget) || rawTarget.startsWith("#")) return null;
  const withoutFragment = rawTarget.split("#", 1)[0].split("?", 1)[0];
  if (!withoutFragment || /\{\{.*\}\}/.test(withoutFragment)) return null;
  let decoded;
  try {
    decoded = decodeURIComponent(withoutFragment);
  } catch {
    return { error: `invalid URI encoding: ${rawTarget}` };
  }
  const resolved = decoded.startsWith("/")
    ? path.resolve(repositoryRoot, decoded.slice(1))
    : path.resolve(path.dirname(sourceFile), decoded);
  const relative = path.relative(repositoryRoot, resolved);
  if (relative.startsWith("..") || path.isAbsolute(relative)) {
    return { error: `target escapes repository: ${rawTarget}` };
  }
  return { resolved, relative: relative || "." };
}

export function auditDocumentation(repositoryRoot, files) {
  const broken = [];
  for (const relativeFile of files) {
    const sourceFile = path.join(repositoryRoot, relativeFile);
    const source = fs.readFileSync(sourceFile, "utf8");
    const targets = relativeFile.endsWith(".puml")
      ? extractPlantUmlTargets(source)
      : extractMarkdownTargets(source);
    for (const target of targets) {
      const local = resolveLocalTarget(repositoryRoot, sourceFile, target);
      if (!local) continue;
      if (local.error) broken.push({ file: relativeFile, target, reason: local.error });
      else if (!fs.existsSync(local.resolved)) broken.push({ file: relativeFile, target, reason: "missing" });
    }
  }
  return { fileCount: files.length, broken };
}

export function validateCurrentBaseline(repositoryRoot, baseline) {
  const errors = [];
  if (baseline.schemaVersion !== 1) errors.push("documentation baseline schemaVersion must be 1");
  for (const relativeFile of baseline.currentDocuments ?? []) {
    const filePath = path.resolve(repositoryRoot, relativeFile);
    const relative = path.relative(repositoryRoot, filePath);
    if (relative.startsWith("..") || path.isAbsolute(relative)) {
      errors.push(`current document escapes repository: ${relativeFile}`);
    } else if (!fs.existsSync(filePath)) {
      errors.push(`current document is missing: ${relativeFile}`);
    } else {
      const content = fs.readFileSync(filePath, "utf8");
      for (const forbidden of baseline.forbiddenCurrentText ?? []) {
        if (content.includes(forbidden)) errors.push(`${relativeFile}: forbidden stale text: ${forbidden}`);
      }
    }
  }
  for (const [relativeFile, requiredValues] of Object.entries(baseline.requiredCurrentText ?? {})) {
    const filePath = path.resolve(repositoryRoot, relativeFile);
    if (!fs.existsSync(filePath)) continue;
    const content = fs.readFileSync(filePath, "utf8");
    for (const required of requiredValues) {
      if (!content.includes(required)) errors.push(`${relativeFile}: required current text is missing: ${required}`);
    }
  }
  return errors;
}

function trackedDocumentation(repositoryRoot) {
  return execFileSync("git", ["ls-files", "*.md", "*.puml"], {
    cwd: repositoryRoot,
    encoding: "utf8",
  }).trim().split(/\r?\n/).filter(Boolean);
}

export function main(argv = process.argv.slice(2)) {
  const strict = argv.includes("--strict");
  const baseline = JSON.parse(fs.readFileSync(DEFAULT_BASELINE_PATH, "utf8"));
  const files = trackedDocumentation(REPOSITORY_ROOT);
  const baselineErrors = validateCurrentBaseline(REPOSITORY_ROOT, baseline);
  const audit = auditDocumentation(REPOSITORY_ROOT, files);
  const currentDocuments = new Set(baseline.currentDocuments ?? []);
  const currentBroken = audit.broken.filter((finding) => currentDocuments.has(finding.file));
  process.stdout.write(`Documentation inventory: ${audit.fileCount} tracked Markdown/PlantUML files\n`);
  process.stdout.write(`Broken local references: ${audit.broken.length}\n`);
  process.stdout.write(`Broken references in current documents: ${currentBroken.length}\n`);
  for (const error of baselineErrors) process.stderr.write(`ERROR: ${error}\n`);
  for (const finding of audit.broken) {
    process.stderr.write(`BROKEN: ${finding.file} -> ${finding.target} (${finding.reason})\n`);
  }
  return strict && (baselineErrors.length > 0 || currentBroken.length > 0) ? 1 : 0;
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  process.exitCode = main();
}
