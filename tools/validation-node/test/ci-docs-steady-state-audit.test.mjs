import test from "node:test";
import assert from "node:assert/strict";

import {
  buildMarkdown,
  hasText,
  parseArgs,
  parseCsv,
  toCsv,
  yesNo,
} from "../src/bin/ci-docs-steady-state-audit.mjs";

test("parseArgs supports flag and key-value options", () => {
  const parsed = parseArgs([
    "--inventory",
    "repos.csv",
    "--output-csv",
    "out.csv",
    "--help",
    "--ref",
    "staging",
  ]);

  assert.equal(parsed.inventory, "repos.csv");
  assert.equal(parsed["output-csv"], "out.csv");
  assert.equal(parsed.help, true);
  assert.equal(parsed.ref, "staging");
});

test("parseCsv parses header and rows", () => {
  const rows = parseCsv(
    "owner,repo,strict_mtls_expected\nCOPUR,repo-a,1\nCOPUR,repo-b,0\n",
  );

  assert.equal(rows.length, 2);
  assert.deepEqual(rows[0], {
    owner: "COPUR",
    repo: "repo-a",
    strict_mtls_expected: "1",
  });
  assert.equal(rows[1].repo, "repo-b");
});

test("toCsv serializes rows in expected order", () => {
  const csv = toCsv(
    [{ repo: "repo-a", status: "PASS" }, { repo: "repo-b", status: "FAIL" }],
    ["repo", "status"],
  );

  assert.equal(csv, "repo,status\nrepo-a,PASS\nrepo-b,FAIL\n");
});

test("hasText and yesNo utility helpers", () => {
  assert.equal(hasText("CI guardrails enabled", /guardrails/i), true);
  assert.equal(hasText("No mention here", /guardrails/i), false);
  assert.equal(yesNo(true), "1");
  assert.equal(yesNo(false), "0");
});

test("buildMarkdown renders summary and matrix", () => {
  const markdown = buildMarkdown(
    [
      {
        repo: "fintechbankx-platform-a",
        required_gates: "1",
        publication_guardrails: "1",
        contributing: "1",
        docs_readme: "1",
        publication_doc: "1",
        readme_ci_ref: "1",
        contrib_ci_ref: "1",
        strict_mtls_expected: "1",
        strict_mtls_present: "1",
        steady_state_status: "PASS",
      },
    ],
    {
      total: 1,
      pass: 1,
      fail: 0,
      strictExpected: 1,
      strictPresent: 1,
    },
    "build/reports/ci-docs-steady-state/ci-docs-steady-state-audit.csv",
  );

  assert.match(markdown, /Repositories audited: \*\*1\*\*/);
  assert.match(markdown, /Strict mTLS expected repos: \*\*1\*\*/);
  assert.match(markdown, /`fintechbankx-platform-a`/);
  assert.match(markdown, /PASS/);
});
