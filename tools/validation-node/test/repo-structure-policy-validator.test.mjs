import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import {
  parseArgs,
  loadPolicy,
  validateRepoStructure,
  formatReport,
  main,
} from "../src/bin/repo-structure-policy-validator.mjs";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");

function createTempRepo(dirs = [], files = []) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "elms-repo-policy-"));
  for (const dir of dirs) {
    fs.mkdirSync(path.join(root, dir), { recursive: true });
  }
  for (const file of files) {
    const full = path.join(root, file.path);
    fs.mkdirSync(path.dirname(full), { recursive: true });
    fs.writeFileSync(full, file.content ?? "", "utf8");
  }
  return root;
}

test("parseArgs parses --root, --policy, --format, and --help flags", () => {
  const defaults = parseArgs([]);
  assert.equal(defaults.root, ".");
  assert.equal(defaults.format, "text");
  assert.equal(defaults.help, false);

  const parsed = parseArgs(["--root", "/tmp/repo", "--policy", "custom.yaml", "--format", "json", "--help"]);
  assert.equal(parsed.root, "/tmp/repo");
  assert.equal(parsed.policy, "custom.yaml");
  assert.equal(parsed.format, "json");
  assert.equal(parsed.help, true);
});

test("current repository passes ELMS-9 / ST-016 structure policy and CI enforcement checks", () => {
  const result = validateRepoStructure({ repoRoot: REPO_ROOT });
  assert.equal(
    result.ok,
    true,
    `Expected current repo to pass structure policy, but found violations:\n${result.violations.join("\n")}`
  );
  assert.equal(result.policy.story, "ST-016");
  assert.equal(result.policy.card, "ELMS-9");
  assert.ok(result.policy.legacyDuplicateRegistry.length >= 1, "Legacy registry must track ST-017 items");
  for (const entry of result.policy.legacyDuplicateRegistry) {
    assert.equal(entry.resolutionStory, "ST-017");
  }
});

test("rejects unapproved top-level directory and non-kebab-case directory names", () => {
  const tmpRepo = createTempRepo(
    ["loan-context", "rogue-scratch-folder", "Bad_UpperCase Dir", "docs/governance", "governance", ".github/workflows"],
    [
      { path: "docs/governance/REPO_STRUCTURE_POLICY.md", content: "# Policy\n" },
      {
        path: "governance/repo-structure-policy.yaml",
        content: fs.readFileSync(path.join(REPO_ROOT, "governance/repo-structure-policy.yaml"), "utf8"),
      },
      {
        path: ".github/workflows/ci.yml",
        content: "jobs:\n  repository-governance:\n    steps:\n      - run: npm run test:governance:coverage --prefix tools/validation-node\n",
      },
    ]
  );

  try {
    const result = validateRepoStructure({ repoRoot: tmpRepo });
    assert.equal(result.ok, false);
    assert.ok(
      result.violations.some((v) => v.includes("rogue-scratch-folder")),
      `Expected unapproved dir violation, got: ${result.violations.join("; ")}`
    );
    assert.ok(
      result.violations.some((v) => v.includes("Bad_UpperCase Dir")),
      `Expected naming violation, got: ${result.violations.join("; ")}`
    );
  } finally {
    fs.rmSync(tmpRepo, { recursive: true, force: true });
  }
});

test("rejects prohibited root files and missing policy document or CI wiring", () => {
  const tmpRepo = createTempRepo(
    ["loan-context", "governance", ".github/workflows"],
    [
      { path: "temp-backup.bak", content: "backup" },
      {
        path: "governance/repo-structure-policy.yaml",
        content: fs.readFileSync(path.join(REPO_ROOT, "governance/repo-structure-policy.yaml"), "utf8"),
      },
      { path: ".github/workflows/ci.yml", content: "jobs:\n  other-job:\n    runs-on: self-hosted\n" },
    ]
  );

  try {
    const result = validateRepoStructure({ repoRoot: tmpRepo });
    assert.equal(result.ok, false);
    assert.ok(result.violations.some((v) => v.includes("temp-backup.bak")));
    assert.ok(result.violations.some((v) => v.includes("REPO_STRUCTURE_POLICY.md")));
    assert.ok(result.violations.some((v) => v.includes("repository-governance")));
  } finally {
    fs.rmSync(tmpRepo, { recursive: true, force: true });
  }
});

test("loadPolicy throws when manifest is missing and formatReport supports text and json", () => {
  assert.throws(() => loadPolicy("/nonexistent/policy.yaml"));

  const okText = formatReport({ ok: true, violations: [], checkedDirectories: 5 }, "text");
  assert.match(okText, /PASS/);

  const failJson = JSON.parse(
    formatReport({ ok: false, violations: ["bad dir"], checkedDirectories: 2 }, "json")
  );
  assert.equal(failJson.ok, false);
  assert.deepEqual(failJson.violations, ["bad dir"]);
});

test("main supports --help and shell wrapper executes cleanly against repository root", () => {
  const helpCode = main(["--help"]);
  assert.equal(helpCode, 0);

  const okCode = main(["--root", REPO_ROOT, "--format", "json"]);
  assert.equal(okCode, 0);

  const output = execFileSync("bash", ["tools/validation/validate-repo-structure-policy.sh"], {
    cwd: REPO_ROOT,
    encoding: "utf8",
  });
  assert.match(output, /PASS/);
});
