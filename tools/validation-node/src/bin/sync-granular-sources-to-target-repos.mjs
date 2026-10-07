#!/usr/bin/env node

import fs from "fs";
import os from "os";
import path from "path";
import { execFileSync } from "child_process";

const REPO_ROOT = path.resolve(process.cwd());
const ORG = process.env.GH_ORG || "COPUR";
const BRANCH = process.env.SYNC_BRANCH || "chore/granular-source-sync-20260313";
const OPEN_PR = process.env.OPEN_PR !== "false";
const DRY_RUN = process.env.DRY_RUN === "true";
const MAP_PATH = process.env.MAP_PATH || path.join(REPO_ROOT, "tools/validation-node/src/config/repo-granular-source-mapping-2026-03-13.json");
const SYNC_DATE = process.env.SYNC_DATE || "2026-03-13";
const WORK_DIR = process.env.SYNC_WORK_DIR || fs.mkdtempSync(path.join(os.tmpdir(), "fintechbankx-granular-sync-"));

const EXCLUDES = [
  ".git",
  ".gradle",
  "build",
  "out",
  ".idea",
  "node_modules",
  ".DS_Store",
  "*.iml",
  "*.log",
  ".coverage",
  ".pytest_cache",
  ".jqwik-database",
  ".terraform",
  ".terraform.lock.hcl",
  "__pycache__",
  ".venv-openapi",
  ".venv-validation"
];

function log(msg) {
  process.stdout.write(`[granular-sync] ${msg}\n`);
}

function run(cmd, args, options = {}) {
  const pretty = `${cmd} ${args.join(" ")}`;
  if (DRY_RUN) {
    log(`[dry-run] ${pretty}`);
    return "";
  }
  return execFileSync(cmd, args, {
    cwd: options.cwd || REPO_ROOT,
    stdio: options.stdio || ["ignore", "pipe", "pipe"],
    encoding: "utf8"
  });
}

function runOrThrow(cmd, args, options = {}) {
  try {
    return run(cmd, args, options);
  } catch (error) {
    const stderr = error?.stderr?.toString?.() || error?.message || "unknown error";
    throw new Error(`Command failed: ${cmd} ${args.join(" ")}\n${stderr}`);
  }
}

function exists(p) {
  return fs.existsSync(p);
}

function ensureDir(p) {
  fs.mkdirSync(p, { recursive: true });
}

// rsync excludes match any path component, so "out" and "build" would also drop
// source packages such as domain/port/out. Keep directories under src/ first.
const SOURCE_INCLUDES = ["src/**/out/", "src/**/build/"];

function copyDir(srcAbs, destAbs) {
  ensureDir(destAbs);
  const args = ["-a"];
  for (const inc of SOURCE_INCLUDES) {
    args.push(`--include=${inc}`);
  }
  for (const ex of EXCLUDES) {
    args.push(`--exclude=${ex}`);
  }
  args.push(`${srcAbs}/`, `${destAbs}/`);
  runOrThrow("rsync", args, { cwd: REPO_ROOT, stdio: "inherit" });
}

function copyFile(srcAbs, destAbs) {
  ensureDir(path.dirname(destAbs));
  if (!DRY_RUN) {
    fs.copyFileSync(srcAbs, destAbs);
  } else {
    log(`[dry-run] copy ${srcAbs} -> ${destAbs}`);
  }
}

function copyAllowlistedEntries(entries, repoDir) {
  for (const entry of entries) {
    const src = entry?.src;
    const dest = entry?.dest;
    if (!src || !dest) {
      log("[warn] allowlist entry missing src/dest");
      continue;
    }

    const srcAbs = path.join(REPO_ROOT, src);
    const destAbs = path.join(repoDir, dest);
    if (!exists(srcAbs)) {
      log(`[warn] missing allowlist source: ${src}`);
      continue;
    }

    const stat = fs.statSync(srcAbs);
    if (stat.isDirectory()) {
      copyDir(srcAbs, destAbs);
    } else if (stat.isFile()) {
      copyFile(srcAbs, destAbs);
    } else {
      log(`[warn] skipping unsupported allowlist entry type: ${src}`);
    }
  }
}

function listDirectories(absPath) {
  if (!exists(absPath)) {
    return [];
  }
  return fs
    .readdirSync(absPath, { withFileTypes: true })
    .filter((d) => d.isDirectory())
    .map((d) => d.name);
}

function pruneOpenFinancePackages(repoDir, capability) {
  const allowed = new Set(["application", "domain", "infrastructure", capability]);
  const modules = ["open-finance-application", "open-finance-domain", "open-finance-infrastructure"];
  const sourceSets = ["main", "test", "integrationTest", "functionalTest"];

  for (const moduleName of modules) {
    for (const sourceSet of sourceSets) {
      const base = path.join(repoDir, moduleName, "src", sourceSet, "java", "com", "enterprise", "openfinance");
      if (!exists(base)) {
        continue;
      }
      const topLevelPackages = listDirectories(base);
      for (const pkg of topLevelPackages) {
        if (!allowed.has(pkg)) {
          const removePath = path.join(base, pkg);
          if (!DRY_RUN) {
            fs.rmSync(removePath, { recursive: true, force: true });
          } else {
            log(`[dry-run] remove ${removePath}`);
          }
        }
      }
    }
  }
}

function applyRule(rule, repoDir) {
  if (rule.type === "dir") {
    const srcAbs = path.join(REPO_ROOT, rule.src);
    const destAbs = path.join(repoDir, rule.dest);
    if (!exists(srcAbs)) {
      log(`[warn] missing source directory: ${rule.src}`);
      return;
    }
    copyDir(srcAbs, destAbs);
    return;
  }

  if (rule.type === "file") {
    const srcAbs = path.join(REPO_ROOT, rule.src);
    const destAbs = path.join(repoDir, rule.dest);
    if (!exists(srcAbs)) {
      log(`[warn] missing source file: ${rule.src}`);
      return;
    }
    copyFile(srcAbs, destAbs);
    return;
  }

  if (rule.type === "open_finance_capability") {
    const srcAbs = path.join(REPO_ROOT, "open-finance-context");
    if (!exists(srcAbs)) {
      log("[warn] missing source directory: open-finance-context");
      return;
    }
    copyDir(srcAbs, repoDir);
    pruneOpenFinancePackages(repoDir, rule.capability);
    return;
  }

  if (rule.type === "allowlist") {
    const entries = Array.isArray(rule.entries) ? rule.entries : [];
    if (!entries.length) {
      log("[warn] allowlist rule has no entries");
      return;
    }
    copyAllowlistedEntries(entries, repoDir);
    return;
  }

  throw new Error(`Unsupported rule type: ${rule.type}`);
}

function writeMigrationNotes(repoDir, repoName, rules) {
  const lines = [];
  lines.push("# Migration Granularity Notes");
  lines.push("");
  lines.push(`- Repository: \`${repoName}\``);
  lines.push(`- Source monorepo: \`enterprise-loan-management-system\``);
  lines.push(`- Sync date: \`${SYNC_DATE}\``);
  lines.push(`- Sync branch: \`${BRANCH}\``);
  lines.push("");
  lines.push("## Applied Rules");
  lines.push("");
  for (const rule of rules) {
    if (rule.type === "open_finance_capability") {
      lines.push(`- capability extraction: \`${rule.capability}\` from \`open-finance-context\``);
    } else if (rule.type === "allowlist") {
      lines.push("- allowlist:");
      for (const entry of rule.entries || []) {
        lines.push(`  - \`${entry.src}\` -> \`${entry.dest}\``);
      }
    } else if (rule.type === "dir") {
      lines.push(`- dir: \`${rule.src}\` -> \`${rule.dest}\``);
    } else if (rule.type === "file") {
      lines.push(`- file: \`${rule.src}\` -> \`${rule.dest}\``);
    }
  }
  lines.push("");
  lines.push("## Notes");
  lines.push("");
  lines.push("- This is an extraction seed for bounded-context split migration.");
  lines.push("- Follow-up refactoring may be needed to remove residual cross-context coupling.");
  lines.push("- Build artifacts and local machine files are excluded by policy.");
  lines.push("");
  const notePath = path.join(repoDir, "MIGRATION_GRANULARITY.md");
  if (!DRY_RUN) {
    fs.writeFileSync(notePath, `${lines.join("\n")}\n`, "utf8");
  } else {
    log(`[dry-run] write ${notePath}`);
  }
}

function getOpenPrUrl(repoName) {
  try {
    const out = run(
      "gh",
      ["pr", "list", "-R", `${ORG}/${repoName}`, "--head", BRANCH, "--base", "main", "--state", "open", "--json", "url", "-q", ".[0].url"],
      { cwd: REPO_ROOT }
    ).trim();
    if (!out || out === "null") {
      return "";
    }
    return out;
  } catch {
    return "";
  }
}

function createOrGetPr(repoName) {
  const existing = getOpenPrUrl(repoName);
  if (existing) {
    return existing;
  }

  if (DRY_RUN || !OPEN_PR) {
    return "";
  }

  const title = "chore(migration): seed granular sources from enterprise monorepo";
  const body = [
    "Automated granular extraction seed from the source monorepo.",
    "",
    "- Applies bounded-context aligned source sync rules",
    `- Sync branch: \`${BRANCH}\``,
    `- Sync date: \`${SYNC_DATE}\``,
    "",
    "Review checklist:",
    "- [ ] Verify capability ownership boundaries",
    "- [ ] Verify contracts and docs alignment",
    "- [ ] Verify no cross-context leakage before merge"
  ].join("\n");

  return runOrThrow(
    "gh",
    ["pr", "create", "-R", `${ORG}/${repoName}`, "--head", BRANCH, "--base", "main", "--title", title, "--body", body],
    { cwd: REPO_ROOT }
  ).trim();
}

function repoCommitSha(repoDir) {
  return runOrThrow("git", ["rev-parse", "--short", "HEAD"], { cwd: repoDir }).trim();
}

function stagedFileCount(repoDir) {
  const status = runOrThrow("git", ["status", "--porcelain"], { cwd: repoDir });
  if (!status.trim()) {
    return 0;
  }
  return status.trim().split("\n").length;
}

function processRepo(entry) {
  const repoName = entry.repo;
  const repoUrl = `https://github.com/${ORG}/${repoName}.git`;
  const repoDir = path.join(WORK_DIR, repoName);
  const result = {
    repo: repoName,
    status: "ok",
    filesChanged: 0,
    commit: "",
    pr: "",
    note: ""
  };

  try {
    if (!exists(repoDir)) {
      runOrThrow("git", ["clone", repoUrl, repoDir], { cwd: WORK_DIR, stdio: "inherit" });
    }

    runOrThrow("git", ["fetch", "origin"], { cwd: repoDir, stdio: "inherit" });
    runOrThrow("git", ["checkout", "-B", BRANCH, "origin/main"], { cwd: repoDir, stdio: "inherit" });

    for (const rule of entry.rules) {
      applyRule(rule, repoDir);
    }

    writeMigrationNotes(repoDir, repoName, entry.rules);

    if (!DRY_RUN) {
      runOrThrow("git", ["add", "-A"], { cwd: repoDir, stdio: "inherit" });
      result.filesChanged = stagedFileCount(repoDir);

      if (result.filesChanged === 0) {
        result.status = "no-change";
        result.note = "No file changes after sync rules";
        return result;
      }

      runOrThrow("git", ["commit", "-m", "chore(migration): seed granular sources from monorepo"], { cwd: repoDir, stdio: "inherit" });
      result.commit = repoCommitSha(repoDir);
      runOrThrow("git", ["push", "-u", "origin", BRANCH, "--force-with-lease"], { cwd: repoDir, stdio: "inherit" });
      result.pr = createOrGetPr(repoName);
      return result;
    }

    result.status = "dry-run";
    return result;
  } catch (error) {
    result.status = "error";
    result.note = String(error.message || error);
    return result;
  }
}

function writeReport(results) {
  const reportPath = path.join(
    REPO_ROOT,
    "docs/enterprisearchitecture/implementation-development/transformation/outputs/repo-granular-source-sync-report-2026-03-13.md"
  );
  ensureDir(path.dirname(reportPath));

  const lines = [];
  lines.push("# Granular Source Sync Report (2026-03-13)");
  lines.push("");
  lines.push(`- Organization: \`${ORG}\``);
  lines.push(`- Branch: \`${BRANCH}\``);
  lines.push(`- Work directory: \`${WORK_DIR}\``);
  lines.push(`- Dry run: \`${DRY_RUN}\``);
  lines.push("");
  lines.push("| Repo | Status | Files Changed | Commit | PR | Note |");
  lines.push("|---|---|---:|---|---|---|");
  for (const r of results) {
    const note = (r.note || "").replace(/\n/g, " ").replace(/\|/g, "\\|");
    lines.push(`| ${r.repo} | ${r.status} | ${r.filesChanged || 0} | ${r.commit || "-"} | ${r.pr || "-"} | ${note || "-"} |`);
  }

  const summary = results.reduce(
    (acc, r) => {
      acc.total += 1;
      if (r.status === "ok") acc.ok += 1;
      if (r.status === "no-change") acc.noChange += 1;
      if (r.status === "error") acc.error += 1;
      return acc;
    },
    { total: 0, ok: 0, noChange: 0, error: 0 }
  );

  lines.push("");
  lines.push("## Summary");
  lines.push("");
  lines.push(`- Total: ${summary.total}`);
  lines.push(`- Updated and pushed: ${summary.ok}`);
  lines.push(`- No change: ${summary.noChange}`);
  lines.push(`- Errors: ${summary.error}`);
  lines.push("");

  if (!DRY_RUN) {
    fs.writeFileSync(reportPath, `${lines.join("\n")}\n`, "utf8");
  } else {
    log(`[dry-run] write ${reportPath}`);
  }

  return reportPath;
}

function main() {
  if (!exists(MAP_PATH)) {
    throw new Error(`Mapping file not found: ${MAP_PATH}`);
  }

  log(`Using mapping file: ${MAP_PATH}`);
  log(`Working directory: ${WORK_DIR}`);

  const map = JSON.parse(fs.readFileSync(MAP_PATH, "utf8"));
  const repos = map.repos || [];
  if (!repos.length) {
    throw new Error("No repositories found in mapping file.");
  }

  const results = [];
  for (const repoEntry of repos) {
    log(`Processing ${repoEntry.repo}`);
    const result = processRepo(repoEntry);
    results.push(result);
    log(`Result ${repoEntry.repo}: ${result.status}`);
  }

  const reportPath = writeReport(results);
  log(`Report written: ${reportPath}`);

  const errors = results.filter((r) => r.status === "error");
  if (errors.length) {
    throw new Error(`Sync completed with ${errors.length} error(s). Check report: ${reportPath}`);
  }
}

main();
