import test from "node:test";
import assert from "node:assert/strict";

import {
  buildMarkdown,
  evaluateBranchProtection,
  parseArgs,
  splitCsvList,
  toCsv,
  yesNo,
} from "../src/bin/branch-protection-matrix-audit.mjs";

test("splitCsvList handles defaults and trimming", () => {
  assert.deepEqual(splitCsvList("", ["a", "b"]), ["a", "b"]);
  assert.deepEqual(splitCsvList(" main,dev , staging ", []), [
    "main",
    "dev",
    "staging",
  ]);
});

test("parseArgs parses option values and boolean flags", () => {
  const args = parseArgs([
    "--inventory",
    "repos.csv",
    "--branches",
    "main,dev",
    "--help",
  ]);
  assert.equal(args.inventory, "repos.csv");
  assert.equal(args.branches, "main,dev");
  assert.equal(args.help, true);
});

test("evaluateBranchProtection returns FAIL for unprotected branch", () => {
  const row = evaluateBranchProtection({
    owner: "COPUR",
    repo: "sample-repo",
    branch: "main",
    protection: null,
    strictMtlsExpected: false,
    requiredContexts: ["ci/build", "ci/test", "ci/security"],
  });

  assert.equal(row.status, "FAIL");
  assert.equal(row.failure_reason, "branch_not_protected");
  assert.equal(row.missing_contexts, "ci/build|ci/test|ci/security");
});

test("evaluateBranchProtection detects missing strict-mtls where expected", () => {
  const row = evaluateBranchProtection({
    owner: "COPUR",
    repo: "platform-repo",
    branch: "dev",
    strictMtlsExpected: true,
    requiredContexts: ["ci/build", "ci/test", "ci/security"],
    protection: {
      required_status_checks: {
        strict: true,
        contexts: ["ci/build", "ci/test", "ci/security"],
      },
      required_pull_request_reviews: {
        required_approving_review_count: 1,
      },
    },
  });

  assert.equal(row.status, "FAIL");
  assert.equal(row.failure_reason, "missing_required_status_checks");
  assert.equal(row.missing_contexts, "strict-mtls");
});

test("evaluateBranchProtection PASS when policy is satisfied", () => {
  const row = evaluateBranchProtection({
    owner: "COPUR",
    repo: "platform-repo",
    branch: "main",
    strictMtlsExpected: true,
    requiredContexts: ["ci/build", "ci/test", "ci/security"],
    protection: {
      required_status_checks: {
        strict: true,
        contexts: ["ci/build", "ci/test", "ci/security", "strict-mtls"],
      },
      required_pull_request_reviews: {
        required_approving_review_count: 2,
      },
    },
  });

  assert.equal(row.status, "PASS");
  assert.equal(row.failure_reason, "");
  assert.equal(row.missing_contexts, "");
});

test("csv and markdown rendering are stable", () => {
  const rows = [
    {
      owner: "COPUR",
      repo: "repo-a",
      branch: "main",
      protected: "1",
      strict: "1",
      approvals_expected: "2",
      approvals_actual: "2",
      required_contexts_expected: "ci/build|ci/test|ci/security",
      required_contexts_actual: "ci/build|ci/test|ci/security",
      missing_contexts: "",
      strict_mtls_expected: "0",
      status: "PASS",
      failure_reason: "",
    },
  ];

  const csv = toCsv(rows, [
    "owner",
    "repo",
    "branch",
    "status",
    "failure_reason",
  ]);
  assert.equal(csv, "owner,repo,branch,status,failure_reason\nCOPUR,repo-a,main,PASS,\n");

  const md = buildMarkdown(rows, { repos: 1, rows: 1, pass: 1, fail: 0 }, "out.csv");
  assert.match(md, /Branch Protection Matrix Audit/);
  assert.match(md, /Repositories audited: \*\*1\*\*/);
  assert.match(md, /`repo-a`/);
});

test("yesNo helper", () => {
  assert.equal(yesNo(true), "1");
  assert.equal(yesNo(false), "0");
});
