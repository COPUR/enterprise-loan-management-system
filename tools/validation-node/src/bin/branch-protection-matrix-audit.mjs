#!/usr/bin/env node

import fs from "node:fs";
import path from "node:path";
import process from "node:process";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const DEFAULT_BRANCHES = ["main", "dev", "staging"];
const DEFAULT_REQUIRED_CONTEXTS = ["ci/build", "ci/test", "ci/security"];

function parseArgs(argv) {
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

function splitCsvList(value, fallback) {
  if (!value) {
    return fallback;
  }
  return value
    .split(",")
    .map((it) => it.trim())
    .filter(Boolean);
}

function parseCsv(content) {
  const lines = content.trim().split(/\r?\n/);
  if (lines.length < 2) {
    return [];
  }
  const headers = lines[0].split(",");
  return lines.slice(1).map((line) => {
    const cols = line.split(",");
    const row = {};
    headers.forEach((h, idx) => {
      row[h] = cols[idx] ?? "";
    });
    return row;
  });
}

function toCsv(rows, headers) {
  const lines = [headers.join(",")];
  for (const row of rows) {
    lines.push(headers.map((h) => row[h] ?? "").join(","));
  }
  return `${lines.join("\n")}\n`;
}

function ensureDirFor(filePath) {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
}

function ghApiJson(endpoint) {
  try {
    const raw = execFileSync("gh", ["api", endpoint], {
      encoding: "utf8",
      stdio: ["ignore", "pipe", "pipe"],
      env: {
        ...process.env,
        GH_TOKEN: process.env.GH_TOKEN || process.env.GITHUB_TOKEN || "",
      },
    });
    return { found: true, data: JSON.parse(raw) };
  } catch (error) {
    const stderr = String(error.stderr || "");
    if (stderr.includes("404") || stderr.includes("Not Found")) {
      return { found: false, data: null };
    }
    throw new Error(`gh api failed for ${endpoint}: ${stderr || error.message}`);
  }
}

function expectedApprovalsForBranch(branch) {
  if (branch === "main") {
    return 2;
  }
  if (branch === "dev" || branch === "staging") {
    return 1;
  }
  return 1;
}

function yesNo(flag) {
  return flag ? "1" : "0";
}

function evaluateBranchProtection({
  repo,
  owner,
  branch,
  protection,
  strictMtlsExpected,
  requiredContexts,
}) {
  if (!protection) {
    return {
      owner,
      repo,
      branch,
      protected: "0",
      strict: "0",
      approvals_expected: String(expectedApprovalsForBranch(branch)),
      approvals_actual: "0",
      required_contexts_expected: requiredContexts.join("|"),
      required_contexts_actual: "",
      missing_contexts: requiredContexts.join("|"),
      strict_mtls_expected: yesNo(strictMtlsExpected),
      status: "FAIL",
      failure_reason: "branch_not_protected",
    };
  }

  const requiredStatusChecks = protection.required_status_checks || {};
  const actualContexts = Array.isArray(requiredStatusChecks.contexts)
    ? requiredStatusChecks.contexts
    : [];
  const strict = Boolean(requiredStatusChecks.strict);

  const reviewPolicy = protection.required_pull_request_reviews || {};
  const approvalsActual =
    Number(reviewPolicy.required_approving_review_count) || 0;
  const approvalsExpected = expectedApprovalsForBranch(branch);

  const expected = [...requiredContexts];
  if (strictMtlsExpected) {
    expected.push("strict-mtls");
  }

  const missing = expected.filter((ctx) => !actualContexts.includes(ctx));

  const pass =
    strict && approvalsActual >= approvalsExpected && missing.length === 0;

  let failureReason = "";
  if (!strict) {
    failureReason = "strict_required_checks_disabled";
  } else if (approvalsActual < approvalsExpected) {
    failureReason = "insufficient_required_approvals";
  } else if (missing.length > 0) {
    failureReason = "missing_required_status_checks";
  }

  return {
    owner,
    repo,
    branch,
    protected: "1",
    strict: yesNo(strict),
    approvals_expected: String(approvalsExpected),
    approvals_actual: String(approvalsActual),
    required_contexts_expected: expected.join("|"),
    required_contexts_actual: actualContexts.join("|"),
    missing_contexts: missing.join("|"),
    strict_mtls_expected: yesNo(strictMtlsExpected),
    status: pass ? "PASS" : "FAIL",
    failure_reason: failureReason,
  };
}

function buildMarkdown(rows, summary, outputCsvPath) {
  const outputPathDisplay = path.isAbsolute(outputCsvPath)
    ? path.relative(process.cwd(), outputCsvPath)
    : outputCsvPath;
  const lines = [];
  lines.push("# Branch Protection Matrix Audit");
  lines.push("");
  lines.push("## Summary");
  lines.push(`- Repositories audited: **${summary.repos}**`);
  lines.push(`- Branch rows audited: **${summary.rows}**`);
  lines.push(`- PASS: **${summary.pass}**`);
  lines.push(`- FAIL: **${summary.fail}**`);
  lines.push("");
  lines.push("## Rule Set");
  lines.push("- Protected branches: `main`, `dev`, `staging`");
  lines.push("- Strict required checks must be enabled.");
  lines.push("- Required approvals: `main=2`, `dev=1`, `staging=1`");
  lines.push(
    `- Required contexts baseline: \`${DEFAULT_REQUIRED_CONTEXTS.join("`, `")}\``,
  );
  lines.push("- Platform repos additionally require: `strict-mtls`.");
  lines.push("");
  lines.push("## Compliance Matrix");
  lines.push("");
  lines.push(
    "| Repository | Branch | Protected | Strict | Approvals (Actual/Expected) | Missing Contexts | Status | Reason |",
  );
  lines.push("|---|---|---|---|---|---|---|---|");
  const sorted = [...rows].sort((a, b) => {
    const byRepo = a.repo.localeCompare(b.repo);
    if (byRepo !== 0) {
      return byRepo;
    }
    return a.branch.localeCompare(b.branch);
  });
  for (const row of sorted) {
    lines.push(
      `| \`${row.repo}\` | \`${row.branch}\` | ${row.protected === "1" ? "Yes" : "No"} | ${row.strict === "1" ? "Yes" : "No"} | ${row.approvals_actual}/${row.approvals_expected} | ${row.missing_contexts || "-"} | ${row.status} | ${row.failure_reason || "-"} |`,
    );
  }
  lines.push("");
  lines.push("## Source Artifact");
  lines.push(`- \`${outputPathDisplay}\``);
  lines.push("");
  return `${lines.join("\n")}\n`;
}

function runAudit({
  inventoryPath,
  outputCsvPath,
  outputMdPath,
  branches,
  requiredContexts,
}) {
  if (!fs.existsSync(inventoryPath)) {
    throw new Error(`Inventory file not found: ${inventoryPath}`);
  }

  const inventory = parseCsv(fs.readFileSync(inventoryPath, "utf8"));
  const rows = [];

  for (const repoRow of inventory) {
    const owner = repoRow.owner;
    const repo = repoRow.repo;
    const strictMtlsExpected = repoRow.strict_mtls_expected === "1";

    for (const branch of branches) {
      const endpoint = `repos/${owner}/${repo}/branches/${branch}/protection`;
      const result = ghApiJson(endpoint);
      const row = evaluateBranchProtection({
        owner,
        repo,
        branch,
        protection: result.found ? result.data : null,
        strictMtlsExpected,
        requiredContexts,
      });
      rows.push(row);
    }
  }

  const pass = rows.filter((row) => row.status === "PASS").length;
  const fail = rows.length - pass;

  const headers = [
    "owner",
    "repo",
    "branch",
    "protected",
    "strict",
    "approvals_expected",
    "approvals_actual",
    "required_contexts_expected",
    "required_contexts_actual",
    "missing_contexts",
    "strict_mtls_expected",
    "status",
    "failure_reason",
  ];

  ensureDirFor(outputCsvPath);
  ensureDirFor(outputMdPath);
  fs.writeFileSync(outputCsvPath, toCsv(rows, headers));
  fs.writeFileSync(
    outputMdPath,
    buildMarkdown(
      rows,
      {
        repos: inventory.length,
        rows: rows.length,
        pass,
        fail,
      },
      outputCsvPath,
    ),
  );

  console.log(
    `branch-protection-audit: repos=${inventory.length} rows=${rows.length} pass=${pass} fail=${fail}`,
  );
  console.log(`csv=${outputCsvPath}`);
  console.log(`md=${outputMdPath}`);

  return { rows, pass, fail };
}

function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    console.log(
      "Usage: node branch-protection-matrix-audit.mjs [--inventory <csv>] [--output-csv <path>] [--output-md <path>] [--branches <comma list>] [--required-contexts <comma list>]",
    );
    process.exit(0);
  }

  const inventoryPath =
    args.inventory ||
    "docs/enterprisearchitecture/implementation-development/transformation/config/fintechbankx-steady-state-repos.csv";
  const outputCsvPath =
    args["output-csv"] ||
    "build/reports/branch-protection/branch-protection-matrix-audit.csv";
  const outputMdPath =
    args["output-md"] ||
    "build/reports/branch-protection/BRANCH_PROTECTION_MATRIX_AUDIT.md";
  const branches = splitCsvList(args.branches, DEFAULT_BRANCHES);
  const requiredContexts = splitCsvList(
    args["required-contexts"],
    DEFAULT_REQUIRED_CONTEXTS,
  );

  const result = runAudit({
    inventoryPath,
    outputCsvPath,
    outputMdPath,
    branches,
    requiredContexts,
  });

  if (result.fail > 0) {
    process.exit(1);
  }
}

const isDirectExecution =
  process.argv[1] &&
  path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url));

if (isDirectExecution) {
  main();
}

export {
  buildMarkdown,
  evaluateBranchProtection,
  parseArgs,
  parseCsv,
  runAudit,
  splitCsvList,
  toCsv,
  yesNo,
};
