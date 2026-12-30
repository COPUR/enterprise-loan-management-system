import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import YAML from "yaml";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");
const FEATURE_PATH = path.join(REPO_ROOT, "features/backlog/elms_10.feature");
const MANIFEST_PATH = path.join(REPO_ROOT, "governance/folder-ownership-mapping.yaml");
const VALIDATOR_PATH = path.join(
  REPO_ROOT,
  "tools/validation-node/src/bin/folder-ownership-mapping-validator.mjs",
);
const SHELL_WRAPPER_PATH = path.join(
  REPO_ROOT,
  "tools/validation/validate-folder-ownership-mapping.sh",
);
const OWNERSHIP_DOC_PATH = path.join(REPO_ROOT, "docs/architecture/MODULE_OWNERSHIP_MAP.md");
const CODEOWNERS_PATH = path.join(REPO_ROOT, ".github/CODEOWNERS");
const AUDIT_DOC_PATH = path.join(REPO_ROOT, "docs/audit/ELMS-10-FOLDER-OWNERSHIP-MAPPING-AUDIT.md");

const REQUIRED_DUPLICATE_AND_LEGACY_PATHS = [
  ".tmp_exec",
  ".tmp_fbx",
  "api",
  "api-contracts",
  "archive",
  "bank-wide-services",
  "bankwide",
  "contracts",
  "infra",
  "infrastructure",
  "loan-service",
  "payment-service",
  "simple-test",
  "src",
  "standalone-test",
  "tdd-test",
  "temp-src",
  "test-plugin-compatibility",
];

function createFixtureRepo(customizeFn) {
  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "elms-10-ownership-"));
  for (const dirName of [
    "loan-context",
    "loan-service",
    "bank-wide-services",
    "bankwide",
    "infrastructure",
    "infra",
    "testing",
    "simple-test",
    "docs/architecture",
    ".github",
    "governance",
  ]) {
    fs.mkdirSync(path.join(tmpRoot, dirName), { recursive: true });
  }
  fs.writeFileSync(path.join(tmpRoot, "loan-service/README.md"), "# Deprecated Root\n");
  fs.writeFileSync(path.join(tmpRoot, "bankwide/README.md"), "# Deprecated Root\n");
  fs.writeFileSync(path.join(tmpRoot, "bank-wide-services/README.md"), "# Deprecated Root\n");
  fs.writeFileSync(
    path.join(tmpRoot, "docs/architecture/MODULE_OWNERSHIP_MAP.md"),
    [
      "# Module Ownership Map",
      "| `loan-context/` | Lending Stream |",
      "| `loan-service/` | Lending Stream | `loan-context` |",
      "| `bank-wide-services/` | Platform Engineering | `common` |",
      "| `bankwide/` | Platform Engineering | `common` |",
      "| `infrastructure/` | Platform Engineering |",
      "| `infra/` | Platform Engineering | `infrastructure` |",
      "| `testing/` | Quality Engineering |",
      "| `simple-test/` | Quality Engineering | `testing` |",
      "| `docs/` | Architecture Board |",
      "| `.github/` | DevSecOps Platform |",
      "| `governance/` | Architecture Board |",
      "",
    ].join("\n"),
  );
  fs.writeFileSync(
    path.join(tmpRoot, ".github/CODEOWNERS"),
    [
      "* @COPUR",
      "/loan-context/ @COPUR",
      "/loan-service/ @COPUR",
      "/bank-wide-services/ @COPUR",
      "/bankwide/ @COPUR",
      "/infrastructure/ @COPUR",
      "/infra/ @COPUR",
      "/testing/ @COPUR",
      "/simple-test/ @COPUR",
      "/docs/ @COPUR",
      "/.github/ @COPUR",
      "/governance/ @COPUR",
      "",
    ].join("\n"),
  );

  const manifest = {
    schemaVersion: "1.0.0",
    card: "ELMS-10",
    story: "ST-017",
    dependencyStories: ["ST-016"],
    ownershipDocument: "docs/architecture/MODULE_OWNERSHIP_MAP.md",
    codeownersPath: ".github/CODEOWNERS",
    canonicalDirectories: [
      {
        path: "loan-context",
        category: "bounded-context",
        owningStream: "Lending Stream",
        supportingOwner: "Risk + Compliance",
        codeownersRule: "/loan-context/",
        policy: "active-canonical",
      },
      {
        path: "infrastructure",
        category: "infrastructure-ops",
        owningStream: "Platform Engineering",
        supportingOwner: "DevSecOps Platform",
        codeownersRule: "/infrastructure/",
        policy: "active-canonical",
      },
      {
        path: "testing",
        category: "build-and-tooling",
        owningStream: "Quality Engineering",
        supportingOwner: "All Streams",
        codeownersRule: "/testing/",
        policy: "active-canonical",
      },
      {
        path: "docs",
        category: "governance-docs",
        owningStream: "Architecture Board",
        supportingOwner: "All Streams",
        codeownersRule: "/docs/",
        policy: "active-canonical",
      },
      {
        path: ".github",
        category: "governance-delivery",
        owningStream: "DevSecOps Platform",
        supportingOwner: "Architecture Board",
        codeownersRule: "/.github/",
        policy: "active-canonical",
      },
      {
        path: "governance",
        category: "governance-docs",
        owningStream: "Architecture Board",
        supportingOwner: "DevSecOps Platform",
        codeownersRule: "/governance/",
        policy: "active-canonical",
      },
    ],
    duplicateAndLegacyMappings: [
      {
        path: "loan-service",
        classification: "deprecated-duplicate-root",
        owningStream: "Lending Stream",
        supportingOwner: "Architecture Board",
        canonicalTarget: "loan-context",
        disposition: "frozen-readme-only-retire-wave-c",
        codeownersRule: "/loan-service/",
        allowResidualFiles: ["loan-service/README.md"],
      },
      {
        path: "bank-wide-services",
        classification: "deprecated-duplicate-root",
        owningStream: "Platform Engineering",
        supportingOwner: "Architecture Board",
        canonicalTarget: "loan-context",
        disposition: "frozen-readme-only-retire-wave-c",
        codeownersRule: "/bank-wide-services/",
        allowResidualFiles: ["bank-wide-services/README.md"],
      },
      {
        path: "bankwide",
        classification: "deprecated-duplicate-root",
        owningStream: "Platform Engineering",
        supportingOwner: "Architecture Board",
        canonicalTarget: "loan-context",
        disposition: "frozen-readme-only-retire-wave-c",
        codeownersRule: "/bankwide/",
        allowResidualFiles: ["bankwide/README.md"],
      },
      {
        path: "infra",
        classification: "duplicate-iac-root",
        owningStream: "Platform Engineering",
        supportingOwner: "DevSecOps Platform",
        canonicalTarget: "infrastructure",
        disposition: "coexisting-iac-consolidate-wave-c",
        codeownersRule: "/infra/",
      },
      {
        path: "simple-test",
        classification: "legacy-test-root",
        owningStream: "Quality Engineering",
        supportingOwner: "Architecture Board",
        canonicalTarget: "testing",
        disposition: "frozen-preserve-tests-consolidate-wave-c",
        codeownersRule: "/simple-test/",
      },
    ],
  };

  if (customizeFn) {
    customizeFn(tmpRoot, manifest);
  }
  const manifestPath = path.join(tmpRoot, "governance/folder-ownership-mapping.yaml");
  if (!fs.existsSync(manifestPath)) {
    fs.writeFileSync(manifestPath, YAML.stringify(manifest));
  }
  return tmpRoot;
}

test("ELMS-10 (@happy): Gherkin feature, manifest, validator, CODEOWNERS, MODULE_OWNERSHIP_MAP, and audit record resolve all top-level and duplicate/legacy folder mappings", async () => {
  assert.ok(fs.existsSync(FEATURE_PATH), "Missing features/backlog/elms_10.feature");
  const featureText = fs.readFileSync(FEATURE_PATH, "utf8");
  assert.match(featureText, /@ELMS-10/);
  assert.match(featureText, /@happy[\s\S]*Scenario: ELMS-10 is implemented as described/);
  assert.match(featureText, /@negative[\s\S]*Scenario: Invalid or incomplete input for ELMS-10 fails closed/);
  assert.match(featureText, /@idempotency[\s\S]*Scenario: Re-running ELMS-10 does not duplicate effects/);

  assert.ok(fs.existsSync(MANIFEST_PATH), "Missing governance/folder-ownership-mapping.yaml");
  assert.ok(fs.existsSync(VALIDATOR_PATH), "Missing folder-ownership-mapping-validator.mjs");
  assert.ok(fs.existsSync(SHELL_WRAPPER_PATH), "Missing validate-folder-ownership-mapping.sh");
  assert.ok(fs.existsSync(AUDIT_DOC_PATH), "Missing docs/audit/ELMS-10-FOLDER-OWNERSHIP-MAPPING-AUDIT.md");

  const manifest = YAML.parse(fs.readFileSync(MANIFEST_PATH, "utf8"));
  assert.equal(manifest.card, "ELMS-10");
  assert.equal(manifest.story, "ST-017");

  const legacyPaths = new Set((manifest.duplicateAndLegacyMappings ?? []).map((item) => item.path));
  for (const requiredLegacy of REQUIRED_DUPLICATE_AND_LEGACY_PATHS) {
    assert.ok(
      legacyPaths.has(requiredLegacy),
      `Manifest duplicateAndLegacyMappings must explicitly resolve '${requiredLegacy}'`,
    );
  }

  const mod = await import(VALIDATOR_PATH);
  const report = mod.validateFolderOwnershipMapping({ repoRoot: REPO_ROOT });
  assert.equal(report.ok, true, `Expected 0 violations on repo root, got:\n${report.violations.join("\n")}`);
  assert.ok(report.checkedTopLevelDirectories >= 50, "Expected all tracked/top-level directories to be checked");

  const wrapperRun = spawnSync("/bin/bash", [SHELL_WRAPPER_PATH], {
    cwd: REPO_ROOT,
    encoding: "utf8",
  });
  assert.equal(wrapperRun.status, 0, wrapperRun.stderr || wrapperRun.stdout);
  assert.match(wrapperRun.stdout, /PASS: Folder ownership mapping validated/);

  const codeowners = fs.readFileSync(CODEOWNERS_PATH, "utf8");
  const ownershipDoc = fs.readFileSync(OWNERSHIP_DOC_PATH, "utf8");
  for (const requiredLegacy of ["bankwide", "bank-wide-services", "loan-service", "payment-service", "infra", "simple-test", "standalone-test", "tdd-test", "temp-src", "src", "archive"]) {
    assert.ok(codeowners.includes(`/${requiredLegacy}/`), `CODEOWNERS must cover /${requiredLegacy}/`);
    assert.ok(ownershipDoc.includes(`\`${requiredLegacy}/\``), `MODULE_OWNERSHIP_MAP.md must document ${requiredLegacy}/`);
  }
});

test("ELMS-10 (@negative): invalid or incomplete folder ownership mapping fails closed without writing partial state", async () => {
  assert.ok(fs.existsSync(VALIDATOR_PATH), "Missing folder-ownership-mapping-validator.mjs");
  const mod = await import(VALIDATOR_PATH);

  // Case 1: unmapped top-level directory on disk + missing canonicalTarget + missing CODEOWNERS entry
  const badRoot = createFixtureRepo((tmpRoot, manifest) => {
    fs.mkdirSync(path.join(tmpRoot, "unmapped-rogue-folder"), { recursive: true });
    manifest.duplicateAndLegacyMappings[0].canonicalTarget = "non-existent-canonical-target";
    manifest.duplicateAndLegacyMappings[1].owningStream = "";
    fs.writeFileSync(
      path.join(tmpRoot, ".github/CODEOWNERS"),
      "* @COPUR\n/loan-context/ @COPUR\n",
    );
  });

  try {
    const beforeSnapshot = fs.readdirSync(badRoot).sort();
    const reportPath = path.join(badRoot, "build/reports/ownership-report.json");
    const cliRun = spawnSync(
      process.execPath,
      [VALIDATOR_PATH, "--root", badRoot, "--output", reportPath],
      { encoding: "utf8" },
    );
    assert.notEqual(cliRun.status, 0, "Validator CLI must exit non-zero on invalid input");
    assert.match(cliRun.stdout + cliRun.stderr, /FAIL:/);
    assert.equal(
      fs.existsSync(reportPath),
      false,
      "Fail-closed rule: no partial report/state file may be written when validation fails",
    );
    assert.deepEqual(fs.readdirSync(badRoot).sort(), beforeSnapshot, "No partial directory mutations allowed");

    const programmatic = mod.validateFolderOwnershipMapping({ repoRoot: badRoot });
    assert.equal(programmatic.ok, false);
    assert.ok(programmatic.violations.some((v) => v.includes("unmapped-rogue-folder")));
    assert.ok(programmatic.violations.some((v) => v.includes("non-existent-canonical-target")));
    assert.ok(programmatic.violations.some((v) => v.includes("owningStream")));
    assert.ok(programmatic.violations.some((v) => v.includes("CODEOWNERS")));
  } finally {
    fs.rmSync(badRoot, { recursive: true, force: true });
  }

  // Case 2: duplicate path registration across canonical and legacy lists fails closed
  const dupRoot = createFixtureRepo((_tmpRoot, manifest) => {
    manifest.canonicalDirectories.push({
      path: "loan-service",
      category: "bounded-context",
      owningStream: "Lending Stream",
      supportingOwner: "Architecture Board",
      codeownersRule: "/loan-service/",
      policy: "active-canonical",
    });
  });
  try {
    const dupReport = mod.validateFolderOwnershipMapping({ repoRoot: dupRoot });
    assert.equal(dupReport.ok, false);
    assert.ok(dupReport.violations.some((v) => v.toLowerCase().includes("duplicate")));
  } finally {
    fs.rmSync(dupRoot, { recursive: true, force: true });
  }
});

test("ELMS-10 (@idempotency): re-running folder ownership mapping validation and report generation produces byte-identical results without duplicates", async () => {
  assert.ok(fs.existsSync(VALIDATOR_PATH), "Missing folder-ownership-mapping-validator.mjs");
  const validRoot = createFixtureRepo();
  try {
    const reportPath = path.join(validRoot, "ownership-report.json");
    const firstRun = spawnSync(
      process.execPath,
      [VALIDATOR_PATH, "--root", validRoot, "--format", "json", "--output", reportPath],
      { encoding: "utf8" },
    );
    assert.equal(firstRun.status, 0, firstRun.stderr || firstRun.stdout);
    assert.ok(fs.existsSync(reportPath), "Report should be written on valid run");
    const firstContent = fs.readFileSync(reportPath, "utf8");
    const firstFiles = fs.readdirSync(validRoot).sort();

    const secondRun = spawnSync(
      process.execPath,
      [VALIDATOR_PATH, "--root", validRoot, "--format", "json", "--output", reportPath],
      { encoding: "utf8" },
    );
    assert.equal(secondRun.status, 0, secondRun.stderr || secondRun.stdout);
    const secondContent = fs.readFileSync(reportPath, "utf8");
    const secondFiles = fs.readdirSync(validRoot).sort();

    assert.equal(secondContent, firstContent, "Idempotent re-run must produce byte-identical JSON output");
    assert.deepEqual(secondFiles, firstFiles, "Idempotent re-run must not create duplicate files");
    assert.equal(secondRun.stdout, firstRun.stdout, "Idempotent re-run stdout must be deterministic");
  } finally {
    fs.rmSync(validRoot, { recursive: true, force: true });
  }
});
