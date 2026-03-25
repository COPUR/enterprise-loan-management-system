#!/usr/bin/env node

import fs from "node:fs";
import path from "node:path";
import process from "node:process";
import { execFileSync } from "node:child_process";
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

function ensureDirFor(filePath) {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
}

export function parseCsv(content) {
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

export function toCsv(rows, headers) {
  const lines = [headers.join(",")];
  for (const row of rows) {
    lines.push(headers.map((h) => row[h] ?? "").join(","));
  }
  return `${lines.join("\n")}\n`;
}

function ghApi(endpoint) {
  try {
    return execFileSync("gh", ["api", endpoint], {
      encoding: "utf8",
      stdio: ["ignore", "pipe", "pipe"],
      env: {
        ...process.env,
        GH_TOKEN: process.env.GH_TOKEN || process.env.GITHUB_TOKEN || "",
      },
    });
  } catch (error) {
    const stderr = String(error.stderr || "");
    if (stderr.includes("404") || stderr.includes("Not Found")) {
      return null;
    }
    throw new Error(`gh api failed for ${endpoint}: ${stderr || error.message}`);
  }
}

function fetchFile(owner, repo, filePath, ref) {
  const endpoint = `repos/${owner}/${repo}/contents/${filePath}?ref=${ref}`;
  const raw = ghApi(endpoint);
  if (raw == null) {
    return null;
  }
  const obj = JSON.parse(raw);
  if (!obj || obj.type !== "file" || !obj.content) {
    return null;
  }
  const b64 = obj.content.replace(/\n/g, "");
  return Buffer.from(b64, "base64").toString("utf8");
}

export function hasText(content, pattern) {
  if (!content) {
    return false;
  }
  return pattern.test(content);
}

export function yesNo(flag) {
  return flag ? "1" : "0";
}

export function buildMarkdown(rows, summary, outputCsvPath) {
  const outputPathDisplay = path.isAbsolute(outputCsvPath)
    ? path.relative(process.cwd(), outputCsvPath)
    : outputCsvPath;
  const lines = [];
  lines.push("# CI Docs Steady-State Audit");
  lines.push("");
  lines.push("## Summary");
  lines.push(`- Repositories audited: **${summary.total}**`);
  lines.push(`- PASS: **${summary.pass}**`);
  lines.push(`- FAIL: **${summary.fail}**`);
  lines.push(`- Strict mTLS expected repos: **${summary.strictExpected}**`);
  lines.push(`- Strict mTLS present on expected repos: **${summary.strictPresent}/${summary.strictExpected}**`);
  lines.push("");
  lines.push("## Rule Set");
  lines.push("- Required in all repos: `required-gates.yml`, `publication-guardrails.yml`, `CONTRIBUTING.md`, `docs/README.md`, `docs/publication/PUBLICATION_GUARDRAILS.md`, README CI reference, CONTRIBUTING CI/check reference.");
  lines.push("- Required in platform repos (`fintechbankx-platform-*`): `strict-mtls-enforcement.yml`.");
  lines.push("");
  lines.push("## Compliance Matrix");
  lines.push("");
  lines.push("| Repository | Required Gates | Publication Guardrails | CONTRIBUTING | docs/README | Publication Doc | README CI Ref | CONTRIBUTING CI Ref | Strict mTLS Expected | Strict mTLS Present | Status |");
  lines.push("|---|---|---|---|---|---|---|---|---|---|---|");
  const sorted = [...rows].sort((a, b) => a.repo.localeCompare(b.repo));
  for (const row of sorted) {
    lines.push(
      `| \`${row.repo}\` | ${row.required_gates === "1" ? "Yes" : "No"} | ${row.publication_guardrails === "1" ? "Yes" : "No"} | ${row.contributing === "1" ? "Yes" : "No"} | ${row.docs_readme === "1" ? "Yes" : "No"} | ${row.publication_doc === "1" ? "Yes" : "No"} | ${row.readme_ci_ref === "1" ? "Yes" : "No"} | ${row.contrib_ci_ref === "1" ? "Yes" : "No"} | ${row.strict_mtls_expected === "1" ? "Yes" : "No"} | ${row.strict_mtls_present === "1" ? "Yes" : "No"} | ${row.steady_state_status} |`,
    );
  }
  lines.push("");
  lines.push("## Source Artifact");
  lines.push(`- \`${outputPathDisplay}\``);
  lines.push("");
  return `${lines.join("\n")}\n`;
}

export function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    console.log("Usage: node ci-docs-steady-state-audit.mjs [--inventory <csv>] [--output-csv <path>] [--output-md <path>] [--ref <branch>]");
    process.exit(0);
  }

  const inventoryPath =
    args.inventory ||
    "docs/enterprisearchitecture/implementation-development/transformation/config/fintechbankx-steady-state-repos.csv";
  const outputCsvPath =
    args["output-csv"] ||
    "build/reports/ci-docs-steady-state/ci-docs-steady-state-audit.csv";
  const outputMdPath =
    args["output-md"] ||
    "build/reports/ci-docs-steady-state/CI_DOCS_STEADY_STATE_AUDIT.md";
  const ref = args.ref || "main";

  if (!fs.existsSync(inventoryPath)) {
    throw new Error(`Inventory file not found: ${inventoryPath}`);
  }

  const inventory = parseCsv(fs.readFileSync(inventoryPath, "utf8"));
  const rows = [];
  let pass = 0;
  let fail = 0;
  let strictExpected = 0;
  let strictPresent = 0;

  for (const repoRow of inventory) {
    const owner = repoRow.owner;
    const repo = repoRow.repo;
    const strictExpectedFlag = repoRow.strict_mtls_expected === "1";

    const requiredGates =
      fetchFile(owner, repo, ".github/workflows/required-gates.yml", ref) != null;
    const publicationGuardrails =
      fetchFile(owner, repo, ".github/workflows/publication-guardrails.yml", ref) !=
      null;
    const strictMtls =
      fetchFile(owner, repo, ".github/workflows/strict-mtls-enforcement.yml", ref) !=
      null;
    const contributing = fetchFile(owner, repo, "CONTRIBUTING.md", ref);
    const docsReadme = fetchFile(owner, repo, "docs/README.md", ref);
    const publicationDoc = fetchFile(
      owner,
      repo,
      "docs/publication/PUBLICATION_GUARDRAILS.md",
      ref,
    );
    const readme = fetchFile(owner, repo, "README.md", ref);

    const readmeRef = hasText(
      readme,
      /CI|pipeline|required gates|guardrail|github actions/i,
    );
    const contributingRef = hasText(
      contributing,
      /CI|pipeline|required checks|pull request|guardrail/i,
    );

    let strictStatus = "NA";
    if (strictExpectedFlag) {
      strictExpected += 1;
      strictStatus = strictMtls ? "PASS" : "FAIL";
      if (strictMtls) {
        strictPresent += 1;
      }
    }

    const steadyPass =
      requiredGates &&
      publicationGuardrails &&
      Boolean(contributing) &&
      Boolean(docsReadme) &&
      Boolean(publicationDoc) &&
      readmeRef &&
      contributingRef &&
      strictStatus !== "FAIL";

    if (steadyPass) {
      pass += 1;
    } else {
      fail += 1;
    }

    rows.push({
      repo,
      owner,
      required_gates: yesNo(requiredGates),
      publication_guardrails: yesNo(publicationGuardrails),
      contributing: yesNo(Boolean(contributing)),
      docs_readme: yesNo(Boolean(docsReadme)),
      publication_doc: yesNo(Boolean(publicationDoc)),
      readme_ci_ref: yesNo(readmeRef),
      contrib_ci_ref: yesNo(contributingRef),
      strict_mtls_expected: yesNo(strictExpectedFlag),
      strict_mtls_present: yesNo(strictMtls),
      strict_mtls_status: strictStatus,
      steady_state_status: steadyPass ? "PASS" : "FAIL",
    });
  }

  const headers = [
    "repo",
    "owner",
    "required_gates",
    "publication_guardrails",
    "contributing",
    "docs_readme",
    "publication_doc",
    "readme_ci_ref",
    "contrib_ci_ref",
    "strict_mtls_expected",
    "strict_mtls_present",
    "strict_mtls_status",
    "steady_state_status",
  ];

  ensureDirFor(outputCsvPath);
  ensureDirFor(outputMdPath);
  fs.writeFileSync(outputCsvPath, toCsv(rows, headers));
  fs.writeFileSync(
    outputMdPath,
    buildMarkdown(
      rows,
      {
        total: rows.length,
        pass,
        fail,
        strictExpected,
        strictPresent,
      },
      outputCsvPath,
    ),
  );

  console.log(
    `ci-docs-steady-state: repos=${rows.length} pass=${pass} fail=${fail} strict_expected=${strictExpected} strict_present=${strictPresent}`,
  );
  console.log(`csv=${outputCsvPath}`);
  console.log(`md=${outputMdPath}`);

  if (fail > 0) {
    process.exit(1);
  }
}

const isDirectExecution =
  process.argv[1] &&
  path.resolve(process.argv[1]) === path.resolve(fileURLToPath(import.meta.url));

if (isDirectExecution) {
  main();
}
