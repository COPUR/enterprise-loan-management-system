import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import YAML from "yaml";
import {
  parseArgs,
  runCli,
  validateRepositoryClassification,
  writeReportAtomically,
} from "../src/bin/repository-classification-validator.mjs";

function makeTempRepo(mutator) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "elms-3-unit-"));
  fs.mkdirSync(path.join(root, "governance/github"), { recursive: true });
  fs.mkdirSync(path.join(root, "docs/architecture"), { recursive: true });
  fs.mkdirSync(path.join(root, "docs/audit"), { recursive: true });
  fs.mkdirSync(path.join(root, ".github"), { recursive: true });

  fs.writeFileSync(path.join(root, "readme.md"), "# Enterprise Loan Management and Open Finance Platform\n");
  fs.writeFileSync(path.join(root, "docs/architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md"), "# Topology\n");
  fs.writeFileSync(path.join(root, "governance/folder-ownership-mapping.yaml"), "schemaVersion: 1\n");
  fs.writeFileSync(path.join(root, "docs/audit/ELMS-3-REPOSITORY-CLASSIFICATION-AUDIT.md"), "# Audit\n");
  fs.writeFileSync(path.join(root, ".github/CODEOWNERS"), "/governance/repository-classification.yaml @COPUR\n");
  fs.writeFileSync(
    path.join(root, "governance/github/organization-topology.yaml"),
    YAML.stringify({
      schemaVersion: 1,
      organization: { login: "fintechbankx" },
      repositories: Array.from({ length: 34 }, (_, i) => ({ name: `repo-${i + 1}` })),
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
        evidenceRefs: ["docs/DEPLOYMENT_GUIDE_COMPREHENSIVE.md"],
      },
      {
        direction: "inbound",
        targetRepo: "enhanced-loan-management",
        edgeType: "name-ref",
        status: "historical-lineage",
        evidenceRefs: ["Dockerfile"],
      },
      {
        direction: "outbound",
        targetRepo: "MasruFi_Framework",
        edgeType: "name-ref",
        status: "historical-lineage",
        evidenceRefs: ["OpenFinanceAccountsController.java"],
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

  if (mutator) {
    mutator(root, manifest);
  }
  fs.writeFileSync(path.join(root, "governance/repository-classification.yaml"), YAML.stringify(manifest));
  return root;
}

test("parseArgs parses valid flags and rejects missing values or unknown flags", () => {
  const parsed = parseArgs(["--root", "/tmp/x", "--manifest", "m.yaml", "--write-report", "r.json", "--json"]);
  assert.equal(parsed.root, path.resolve("/tmp/x"));
  assert.equal(parsed.manifest, "m.yaml");
  assert.equal(parsed.writeReport, "r.json");
  assert.equal(parsed.json, true);

  assert.throws(() => parseArgs(["--root"]), /Missing value for --root/);
  assert.throws(() => parseArgs(["--manifest"]), /Missing value for --manifest/);
  assert.throws(() => parseArgs(["--write-report"]), /Missing value for --write-report/);
  assert.throws(() => parseArgs(["--bogus"]), /Unknown argument: --bogus/);
});

test("validateRepositoryClassification handles missing, unparseable, and empty manifests", () => {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), "elms-3-missing-"));
  try {
    const missing = validateRepositoryClassification(tmp);
    assert.equal(missing.status, "FAIL");
    assert.equal(missing.violations[0].code, "MANIFEST_MISSING");

    fs.mkdirSync(path.join(tmp, "governance"), { recursive: true });
    fs.writeFileSync(path.join(tmp, "governance/repository-classification.yaml"), ": bad: [yaml\n");
    const badYaml = validateRepositoryClassification(tmp);
    assert.equal(badYaml.status, "FAIL");
    assert.equal(badYaml.violations[0].code, "MANIFEST_PARSE_ERROR");

    fs.writeFileSync(path.join(tmp, "governance/repository-classification.yaml"), "null\n");
    const emptyYaml = validateRepositoryClassification(tmp);
    assert.equal(emptyYaml.status, "FAIL");
    assert.equal(emptyYaml.violations[0].code, "MANIFEST_EMPTY");
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});

test("validateRepositoryClassification flags schema, evidence, anonymity, duplicate edge, and cross-reference errors", () => {
  const root = makeTempRepo((r, m) => {
    m.schemaVersion = 2;
    m.card = "";
    m.repository.slug = "";
    m.repository.domains = [];
    m.repository.confidence = "unknown";
    m.repository.sourceAuthority = "yes";
    m.classificationEvidence.eaFileTreeOverlap = 0;
    m.classificationEvidence.readmeHeading = "Wrong Heading";
    m.classificationEvidence.expectedTargetOrg = "other-org";
    m.classificationEvidence.minimumExtractedRepositories = 99;
    m.classificationEvidence.folderOwnershipManifestPath = "governance/missing.yaml";
    m.classificationEvidence.registryDocs = ["docs/does-not-exist.md"];
    m.dependencyEvidence.push({ ...m.dependencyEvidence[0] });
    m.dependencyEvidence.push({ direction: "sideways", targetRepo: "", edgeType: "invalid", evidenceRefs: [] });
    m.crossReferences.auditDocPath = "docs/audit/missing.md";
    fs.writeFileSync(path.join(r, ".github/CODEOWNERS"), "/governance/ @COPUR\n");
  });
  try {
    const res = validateRepositoryClassification(root);
    assert.equal(res.status, "FAIL");
    const codes = new Set(res.violations.map((v) => v.code));
    for (const expected of [
      "SCHEMA_VERSION_INVALID",
      "CARD_MISSING",
      "REPOSITORY_FIELD_MISSING",
      "DOMAINS_MISSING",
      "CONFIDENCE_INVALID",
      "SOURCE_AUTHORITY_INVALID",
      "OVERLAP_OUT_OF_RANGE",
      "README_HEADING_MISMATCH",
      "TARGET_ORG_MISMATCH",
      "EXTRACTED_REPOS_BELOW_MINIMUM",
      "OWNERSHIP_MANIFEST_MISSING",
      "REGISTRY_DOC_NOT_FOUND",
      "DUPLICATE_DEPENDENCY_EDGE",
      "EDGE_DIRECTION_INVALID",
      "EDGE_TARGET_MISSING",
      "EDGE_TYPE_INVALID",
      "EDGE_EVIDENCE_REFS_MISSING",
      "AUDIT_DOC_MISSING",
      "CODEOWNERS_RULE_MISSING",
    ]) {
      assert.ok(codes.has(expected), `Expected violation ${expected} in ${[...codes].join(", ")}`);
    }
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("validateRepositoryClassification detects anonymity leakage, non-English markers, and missing sections", () => {
  const root = makeTempRepo((_r, m) => {
    m.repository = null;
    m.classificationEvidence = null;
    m.dependencyEvidence = null;
    m.crossReferences = null;
    m.note = ["", "Users", "example", "leak"].join("/");
  });
  try {
    const res = validateRepositoryClassification(root);
    assert.equal(res.status, "FAIL");
    const codes = new Set(res.violations.map((v) => v.code));
    assert.ok(codes.has("ANONYMITY_VIOLATION"));
    assert.ok(codes.has("REPOSITORY_SECTION_MISSING"));
    assert.ok(codes.has("EVIDENCE_SECTION_MISSING"));
    assert.ok(codes.has("DEPENDENCY_EVIDENCE_MISSING"));
    assert.ok(codes.has("CROSS_REFERENCES_MISSING"));
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("runCli and writeReportAtomically support human output, JSON output, and idempotent writes", () => {
  const root = makeTempRepo();
  const reportPath = path.join(root, "out/report.json");
  try {
    const rcPass = runCli(["--root", root, "--write-report", reportPath]);
    assert.equal(rcPass, 0);
    const secondWrite = writeReportAtomically(reportPath, JSON.parse(fs.readFileSync(reportPath, "utf8")));
    assert.equal(secondWrite.written, false);

    fs.rmSync(path.join(root, "readme.md"));
    const rcFail = runCli(["--root", root]);
    assert.equal(rcFail, 1);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
