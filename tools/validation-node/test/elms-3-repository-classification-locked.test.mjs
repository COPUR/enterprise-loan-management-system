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
const FEATURE_PATH = path.join(REPO_ROOT, "features/backlog/elms_3.feature");
const MANIFEST_PATH = path.join(REPO_ROOT, "governance/repository-classification.yaml");
const VALIDATOR_PATH = path.join(
  REPO_ROOT,
  "tools/validation-node/src/bin/repository-classification-validator.mjs",
);
const SHELL_WRAPPER_PATH = path.join(
  REPO_ROOT,
  "tools/validation/validate-repository-classification.sh",
);
const AUDIT_DOC_PATH = path.join(
  REPO_ROOT,
  "docs/audit/ELMS-3-REPOSITORY-CLASSIFICATION-AUDIT.md",
);
const CODEOWNERS_PATH = path.join(REPO_ROOT, ".github/CODEOWNERS");

function createFixtureRepo(customizeFn) {
  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "elms-3-classification-"));
  for (const dirName of [
    "governance/github",
    "docs/architecture",
    "docs/audit",
    ".github",
  ]) {
    fs.mkdirSync(path.join(tmpRoot, dirName), { recursive: true });
  }
  fs.writeFileSync(
    path.join(tmpRoot, "readme.md"),
    "# Enterprise Loan Management and Open Finance Platform\n",
  );
  fs.writeFileSync(
    path.join(tmpRoot, "docs/architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md"),
    "# Topology\n",
  );
  fs.writeFileSync(
    path.join(tmpRoot, "governance/folder-ownership-mapping.yaml"),
    "schemaVersion: 1\n",
  );
  fs.writeFileSync(
    path.join(tmpRoot, "docs/audit/ELMS-3-REPOSITORY-CLASSIFICATION-AUDIT.md"),
    "# ELMS-3 Audit\n",
  );
  fs.writeFileSync(
    path.join(tmpRoot, ".github/CODEOWNERS"),
    "/governance/ @COPUR\n/governance/repository-classification.yaml @COPUR\n",
  );

  const topologyRepos = Array.from({ length: 34 }, (_, idx) => ({
    name: `fintechbankx-repo-${idx + 1}`,
    kind: "service",
  }));
  fs.writeFileSync(
    path.join(tmpRoot, "governance/github/organization-topology.yaml"),
    YAML.stringify({
      schemaVersion: 1,
      organization: { login: "fintechbankx" },
      repositories: topologyRepos,
    }),
  );

  const manifest = {
    schemaVersion: 1,
    card: "ELMS-3",
    repository: {
      id: "owner/enterprise-loan-management-system",
      slug: "enterprise-loan-management-system",
      product: "Enterprise Loan Management System (ELMS)",
      productFamily: "FinTechBankX Banking",
      domains: ["Lending", "Open Finance", "Payments", "CBDC"],
      confidence: "high",
      sourceAuthority: true,
    },
    classificationEvidence: {
      readmePath: "readme.md",
      readmeHeading: "Enterprise Loan Management and Open Finance Platform",
      topologyManifestPath: "governance/github/organization-topology.yaml",
      expectedTargetOrg: "fintechbankx",
      minimumExtractedRepositories: 34,
      folderOwnershipManifestPath: "governance/folder-ownership-mapping.yaml",
      registryDocs: [
        "docs/architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md",
        "governance/github/organization-topology.yaml",
        "governance/folder-ownership-mapping.yaml",
      ],
      eaRepository: "fintechbankx-ea",
      eaFileTreeOverlap: 0.69,
    },
    dependencyEvidence: [
      {
        direction: "inbound",
        targetRepo: "MasruFi_Framework",
        edgeType: "name-ref",
        status: "historical-lineage",
        evidenceRefs: [
          "docs/DEPLOYMENT_GUIDE_COMPREHENSIVE.md",
          "docs/DEVELOPER_GUIDE.md",
        ],
      },
      {
        direction: "inbound",
        targetRepo: "enhanced-loan-management",
        edgeType: "name-ref",
        status: "historical-lineage",
        evidenceRefs: ["Dockerfile", "README.md"],
      },
      {
        direction: "outbound",
        targetRepo: "MasruFi_Framework",
        edgeType: "name-ref",
        status: "historical-lineage",
        evidenceRefs: [
          "open-finance-context/open-finance-infrastructure/src/main/java/com/enterprise/openfinance/infrastructure/adapter/input/rest/OpenFinanceAccountsController.java",
        ],
      },
      {
        direction: "outbound",
        targetRepo: "enhanced-loan-management",
        edgeType: "copy-lineage",
        status: "historical-lineage",
        evidenceRefs: ["enterprise-loan-management-system"],
      },
    ],
    crossReferences: {
      auditDocPath: "docs/audit/ELMS-3-REPOSITORY-CLASSIFICATION-AUDIT.md",
      codeownersPath: ".github/CODEOWNERS",
    },
  };

  if (customizeFn) {
    customizeFn(tmpRoot, manifest);
  }

  fs.writeFileSync(
    path.join(tmpRoot, "governance/repository-classification.yaml"),
    YAML.stringify(manifest),
  );
  return tmpRoot;
}

test("ELMS-3 @happy: repository classification manifest, validator, shell wrapper, audit doc, and CODEOWNERS are wired and pass", () => {
  assert.ok(fs.existsSync(FEATURE_PATH), "features/backlog/elms_3.feature must exist");
  assert.ok(fs.existsSync(MANIFEST_PATH), "governance/repository-classification.yaml must exist");
  assert.ok(
    fs.existsSync(VALIDATOR_PATH),
    "tools/validation-node/src/bin/repository-classification-validator.mjs must exist",
  );
  assert.ok(
    fs.existsSync(SHELL_WRAPPER_PATH),
    "tools/validation/validate-repository-classification.sh must exist",
  );
  assert.ok(
    fs.existsSync(AUDIT_DOC_PATH),
    "docs/audit/ELMS-3-REPOSITORY-CLASSIFICATION-AUDIT.md must exist",
  );

  const manifest = YAML.parse(fs.readFileSync(MANIFEST_PATH, "utf8"));
  assert.equal(manifest.card, "ELMS-3");
  assert.equal(manifest.repository.slug, "enterprise-loan-management-system");
  assert.equal(manifest.repository.product, "Enterprise Loan Management System (ELMS)");
  assert.equal(manifest.repository.productFamily, "FinTechBankX Banking");
  assert.equal(manifest.repository.confidence, "high");
  assert.equal(manifest.classificationEvidence.eaFileTreeOverlap, 0.69);

  const codeowners = fs.readFileSync(CODEOWNERS_PATH, "utf8");
  assert.match(codeowners, /\/governance\/repository-classification\.yaml\s+@/);

  const res = spawnSync(
    process.execPath,
    [VALIDATOR_PATH, "--root", REPO_ROOT, "--json"],
    { encoding: "utf8" },
  );
  assert.equal(res.status, 0, `Validator failed: ${res.stderr}\n${res.stdout}`);
  const payload = JSON.parse(res.stdout);
  assert.equal(payload.status, "PASS");
  assert.equal(payload.card, "ELMS-3");
  assert.equal(payload.repositorySlug, "enterprise-loan-management-system");
  assert.equal(payload.dependencyEdgeCount, 4);
  assert.ok(payload.extractedRepositoryCount >= 34);
  assert.equal(payload.violationCount, 0);

  const shellRes = spawnSync("bash", [SHELL_WRAPPER_PATH, REPO_ROOT], { encoding: "utf8" });
  assert.equal(shellRes.status, 0, `Shell wrapper failed: ${shellRes.stderr}\n${shellRes.stdout}`);
});

test("ELMS-3 @negative: invalid or incomplete classification manifest fails closed without writing partial report", () => {
  assert.ok(fs.existsSync(VALIDATOR_PATH), "Validator script must exist");
  const tmpRoot = createFixtureRepo((_root, manifest) => {
    manifest.repository.confidence = "invalid-tier";
    manifest.classificationEvidence.eaFileTreeOverlap = 1.5;
    manifest.dependencyEvidence = manifest.dependencyEvidence.slice(0, 1);
  });
  const reportPath = path.join(tmpRoot, "out/classification-report.json");
  try {
    const res = spawnSync(
      process.execPath,
      [VALIDATOR_PATH, "--root", tmpRoot, "--write-report", reportPath, "--json"],
      { encoding: "utf8" },
    );
    assert.notEqual(res.status, 0, "Invalid manifest must fail closed with non-zero exit code");
    assert.equal(
      fs.existsSync(reportPath),
      false,
      "Failed validation must not write any partial report file",
    );
    const payload = JSON.parse(res.stdout);
    assert.equal(payload.status, "FAIL");
    assert.ok(payload.violationCount >= 3);
  } finally {
    fs.rmSync(tmpRoot, { recursive: true, force: true });
  }
});

test("ELMS-3 @idempotency: re-running validator with report output is byte-identical and creates no duplicate artifacts", () => {
  assert.ok(fs.existsSync(VALIDATOR_PATH), "Validator script must exist");
  const tmpRoot = createFixtureRepo();
  const reportDir = path.join(tmpRoot, "reports");
  const reportPath = path.join(reportDir, "repository-classification.json");
  try {
    const first = spawnSync(
      process.execPath,
      [VALIDATOR_PATH, "--root", tmpRoot, "--write-report", reportPath, "--json"],
      { encoding: "utf8" },
    );
    assert.equal(first.status, 0, `First run failed: ${first.stderr}\n${first.stdout}`);
    const firstContent = fs.readFileSync(reportPath, "utf8");
    const firstMtime = fs.statSync(reportPath).mtimeMs;

    const second = spawnSync(
      process.execPath,
      [VALIDATOR_PATH, "--root", tmpRoot, "--write-report", reportPath, "--json"],
      { encoding: "utf8" },
    );
    assert.equal(second.status, 0, `Second run failed: ${second.stderr}\n${second.stdout}`);
    assert.equal(second.stdout, first.stdout, "Repeated runs must emit identical JSON output");
    assert.equal(
      fs.readFileSync(reportPath, "utf8"),
      firstContent,
      "Repeated runs must keep report content byte-identical",
    );
    assert.equal(
      fs.statSync(reportPath).mtimeMs,
      firstMtime,
      "Idempotent write-on-change must not rewrite unchanged report file",
    );
    assert.deepEqual(
      fs.readdirSync(reportDir),
      ["repository-classification.json"],
      "Repeated runs must not create duplicate files",
    );
  } finally {
    fs.rmSync(tmpRoot, { recursive: true, force: true });
  }
});
