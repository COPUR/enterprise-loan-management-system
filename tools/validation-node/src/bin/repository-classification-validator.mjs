#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import YAML from "yaml";

const ALLOWED_CONFIDENCE = new Set(["high", "medium", "low"]);
const ALLOWED_DIRECTIONS = new Set(["inbound", "outbound"]);
const ALLOWED_EDGE_TYPES = new Set(["name-ref", "copy-lineage", "package-ref", "contract-ref"]);
const REQUIRED_DEPENDENCY_KEYS = [
  "inbound:MasruFi_Framework:name-ref",
  "inbound:enhanced-loan-management:name-ref",
  "outbound:MasruFi_Framework:name-ref",
  "outbound:enhanced-loan-management:copy-lineage",
];
const LOCAL_PATH_PATTERN = new RegExp(
  `${["", "Users", ""].join("/")}|C:\\\\${"Users"}\\\\|${["", "home", ""].join("/")}[A-Za-z0-9_.-]+/`,
);
const TURKISH_CHAR_PATTERN = /[\u00C7\u011E\u0130\u00D6\u015E\u00DC\u00E7\u011F\u0131\u00F6\u015F\u00FC]/;

export function parseArgs(argv) {
  const options = {
    root: process.cwd(),
    manifest: "governance/repository-classification.yaml",
    json: false,
    writeReport: null,
  };
  for (let i = 0; i < argv.length; i += 1) {
    const token = argv[i];
    if (token === "--root") {
      if (i + 1 >= argv.length) {
        throw new Error("Missing value for --root");
      }
      options.root = path.resolve(argv[i + 1]);
      i += 1;
    } else if (token === "--manifest") {
      if (i + 1 >= argv.length) {
        throw new Error("Missing value for --manifest");
      }
      options.manifest = argv[i + 1];
      i += 1;
    } else if (token === "--write-report") {
      if (i + 1 >= argv.length) {
        throw new Error("Missing value for --write-report");
      }
      options.writeReport = argv[i + 1];
      i += 1;
    } else if (token === "--json") {
      options.json = true;
    } else {
      throw new Error(`Unknown argument: ${token}`);
    }
  }
  return options;
}

export function writeReportAtomically(reportPath, payload) {
  const serialized = `${JSON.stringify(payload, null, 2)}\n`;
  if (fs.existsSync(reportPath)) {
    const existing = fs.readFileSync(reportPath, "utf8");
    if (existing === serialized) {
      return { written: false, path: reportPath };
    }
  }
  fs.mkdirSync(path.dirname(reportPath), { recursive: true });
  const tmpPath = `${reportPath}.tmp-${process.pid}`;
  fs.writeFileSync(tmpPath, serialized, "utf8");
  fs.renameSync(tmpPath, reportPath);
  return { written: true, path: reportPath };
}

function addViolation(violations, code, message) {
  violations.push({ code, message });
}

export function validateRepositoryClassification(rootDir, manifestRelPath = "governance/repository-classification.yaml") {
  const resolvedRoot = path.resolve(rootDir);
  const manifestPath = path.isAbsolute(manifestRelPath)
    ? manifestRelPath
    : path.join(resolvedRoot, manifestRelPath);

  const violations = [];
  if (!fs.existsSync(manifestPath)) {
    addViolation(violations, "MANIFEST_MISSING", `Manifest not found: ${manifestRelPath}`);
    return buildReport(violations, null, 0);
  }

  const rawText = fs.readFileSync(manifestPath, "utf8");
  if (LOCAL_PATH_PATTERN.test(rawText)) {
    addViolation(violations, "ANONYMITY_VIOLATION", "Local filesystem path leakage detected in manifest");
  }
  if (TURKISH_CHAR_PATTERN.test(rawText)) {
    addViolation(violations, "ENGLISH_CONTEXT_VIOLATION", "Non-English Turkish characters detected in manifest");
  }

  let manifest;
  try {
    manifest = YAML.parse(rawText);
  } catch (err) {
    addViolation(violations, "MANIFEST_PARSE_ERROR", `Failed to parse YAML manifest: ${err.message}`);
    return buildReport(violations, null, 0);
  }

  if (!manifest || typeof manifest !== "object") {
    addViolation(violations, "MANIFEST_EMPTY", "Manifest root must be a YAML object");
    return buildReport(violations, null, 0);
  }

  if (manifest.schemaVersion !== 1) {
    addViolation(violations, "SCHEMA_VERSION_INVALID", "schemaVersion must be 1");
  }
  if (typeof manifest.card !== "string" || manifest.card.trim().length === 0) {
    addViolation(violations, "CARD_MISSING", "card must be a non-empty string");
  }

  const repo = manifest.repository;
  if (!repo || typeof repo !== "object") {
    addViolation(violations, "REPOSITORY_SECTION_MISSING", "repository section is required");
  } else {
    for (const field of ["id", "slug", "product", "productFamily"]) {
      if (typeof repo[field] !== "string" || repo[field].trim().length === 0) {
        addViolation(violations, "REPOSITORY_FIELD_MISSING", `repository.${field} must be a non-empty string`);
      }
    }
    if (!Array.isArray(repo.domains) || repo.domains.length === 0) {
      addViolation(violations, "DOMAINS_MISSING", "repository.domains must be a non-empty array");
    }
    if (!ALLOWED_CONFIDENCE.has(repo.confidence)) {
      addViolation(
        violations,
        "CONFIDENCE_INVALID",
        `repository.confidence must be one of high|medium|low (got: ${String(repo.confidence)})`,
      );
    }
    if (typeof repo.sourceAuthority !== "boolean") {
      addViolation(violations, "SOURCE_AUTHORITY_INVALID", "repository.sourceAuthority must be a boolean");
    }
  }

  let extractedRepositoryCount = 0;
  const evidence = manifest.classificationEvidence;
  if (!evidence || typeof evidence !== "object") {
    addViolation(violations, "EVIDENCE_SECTION_MISSING", "classificationEvidence section is required");
  } else {
    if (
      typeof evidence.eaFileTreeOverlap !== "number" ||
      Number.isNaN(evidence.eaFileTreeOverlap) ||
      evidence.eaFileTreeOverlap <= 0 ||
      evidence.eaFileTreeOverlap > 1
    ) {
      addViolation(
        violations,
        "OVERLAP_OUT_OF_RANGE",
        `classificationEvidence.eaFileTreeOverlap must be in (0, 1] (got: ${String(evidence.eaFileTreeOverlap)})`,
      );
    }

    const readmeFullPath = path.join(resolvedRoot, String(evidence.readmePath || ""));
    if (!evidence.readmePath || !fs.existsSync(readmeFullPath)) {
      addViolation(violations, "README_MISSING", `README file not found: ${String(evidence.readmePath)}`);
    } else {
      const readmeText = fs.readFileSync(readmeFullPath, "utf8");
      if (!evidence.readmeHeading || !readmeText.includes(evidence.readmeHeading)) {
        addViolation(
          violations,
          "README_HEADING_MISMATCH",
          `README does not contain expected heading: ${String(evidence.readmeHeading)}`,
        );
      }
    }

    const topologyFullPath = path.join(resolvedRoot, String(evidence.topologyManifestPath || ""));
    if (!evidence.topologyManifestPath || !fs.existsSync(topologyFullPath)) {
      addViolation(
        violations,
        "TOPOLOGY_MISSING",
        `Organization topology manifest not found: ${String(evidence.topologyManifestPath)}`,
      );
    } else {
      const topology = YAML.parse(fs.readFileSync(topologyFullPath, "utf8"));
      const actualOrg = topology?.organization?.login;
      if (actualOrg !== evidence.expectedTargetOrg) {
        addViolation(
          violations,
          "TARGET_ORG_MISMATCH",
          `Expected target org '${String(evidence.expectedTargetOrg)}' but found '${String(actualOrg)}'`,
        );
      }
      extractedRepositoryCount = Array.isArray(topology?.repositories) ? topology.repositories.length : 0;
      const minRepos = Number(evidence.minimumExtractedRepositories || 0);
      if (extractedRepositoryCount < minRepos) {
        addViolation(
          violations,
          "EXTRACTED_REPOS_BELOW_MINIMUM",
          `Expected at least ${minRepos} extracted repositories in topology, found ${extractedRepositoryCount}`,
        );
      }
    }

    const ownershipFullPath = path.join(resolvedRoot, String(evidence.folderOwnershipManifestPath || ""));
    if (!evidence.folderOwnershipManifestPath || !fs.existsSync(ownershipFullPath)) {
      addViolation(
        violations,
        "OWNERSHIP_MANIFEST_MISSING",
        `Folder ownership manifest not found: ${String(evidence.folderOwnershipManifestPath)}`,
      );
    }

    if (!Array.isArray(evidence.registryDocs) || evidence.registryDocs.length === 0) {
      addViolation(violations, "REGISTRY_DOCS_MISSING", "classificationEvidence.registryDocs must be non-empty");
    } else {
      for (const docRel of evidence.registryDocs) {
        const docFull = path.join(resolvedRoot, String(docRel));
        if (!fs.existsSync(docFull)) {
          addViolation(violations, "REGISTRY_DOC_NOT_FOUND", `Registry document not found: ${String(docRel)}`);
        }
      }
    }
  }

  const edges = manifest.dependencyEvidence;
  const seenEdgeKeys = new Set();
  if (!Array.isArray(edges) || edges.length === 0) {
    addViolation(violations, "DEPENDENCY_EVIDENCE_MISSING", "dependencyEvidence must be a non-empty array");
  } else {
    for (const edge of edges) {
      if (!edge || typeof edge !== "object") {
        addViolation(violations, "DEPENDENCY_EDGE_INVALID", "Each dependencyEvidence entry must be an object");
        continue;
      }
      if (!ALLOWED_DIRECTIONS.has(edge.direction)) {
        addViolation(violations, "EDGE_DIRECTION_INVALID", `Invalid edge direction: ${String(edge.direction)}`);
      }
      if (typeof edge.targetRepo !== "string" || edge.targetRepo.trim().length === 0) {
        addViolation(violations, "EDGE_TARGET_MISSING", "Dependency edge targetRepo must be a non-empty string");
      }
      if (!ALLOWED_EDGE_TYPES.has(edge.edgeType)) {
        addViolation(violations, "EDGE_TYPE_INVALID", `Invalid edgeType: ${String(edge.edgeType)}`);
      }
      if (!Array.isArray(edge.evidenceRefs) || edge.evidenceRefs.length === 0) {
        addViolation(
          violations,
          "EDGE_EVIDENCE_REFS_MISSING",
          `Dependency edge ${String(edge.targetRepo)} must include non-empty evidenceRefs`,
        );
      }
      const key = `${edge.direction}:${edge.targetRepo}:${edge.edgeType}`;
      if (seenEdgeKeys.has(key)) {
        addViolation(violations, "DUPLICATE_DEPENDENCY_EDGE", `Duplicate dependency edge detected: ${key}`);
      }
      seenEdgeKeys.add(key);
    }

    for (const requiredKey of REQUIRED_DEPENDENCY_KEYS) {
      if (!seenEdgeKeys.has(requiredKey)) {
        addViolation(
          violations,
          "REQUIRED_DEPENDENCY_EDGE_MISSING",
          `Missing required grouping dependency edge: ${requiredKey}`,
        );
      }
    }
  }

  const crossRefs = manifest.crossReferences;
  if (!crossRefs || typeof crossRefs !== "object") {
    addViolation(violations, "CROSS_REFERENCES_MISSING", "crossReferences section is required");
  } else {
    const auditFull = path.join(resolvedRoot, String(crossRefs.auditDocPath || ""));
    if (!crossRefs.auditDocPath || !fs.existsSync(auditFull)) {
      addViolation(violations, "AUDIT_DOC_MISSING", `Audit document not found: ${String(crossRefs.auditDocPath)}`);
    }
    const codeownersFull = path.join(resolvedRoot, String(crossRefs.codeownersPath || ""));
    if (!crossRefs.codeownersPath || !fs.existsSync(codeownersFull)) {
      addViolation(violations, "CODEOWNERS_MISSING", `CODEOWNERS file not found: ${String(crossRefs.codeownersPath)}`);
    } else {
      const codeownersText = fs.readFileSync(codeownersFull, "utf8");
      if (!/\/governance\/repository-classification\.yaml\s+@/.test(codeownersText)) {
        addViolation(
          violations,
          "CODEOWNERS_RULE_MISSING",
          "CODEOWNERS must protect /governance/repository-classification.yaml",
        );
      }
    }
  }

  return buildReport(violations, manifest, extractedRepositoryCount);
}

function buildReport(violations, manifest, extractedRepositoryCount) {
  return {
    status: violations.length === 0 ? "PASS" : "FAIL",
    card: manifest?.card ?? null,
    repositorySlug: manifest?.repository?.slug ?? null,
    productFamily: manifest?.repository?.productFamily ?? null,
    confidence: manifest?.repository?.confidence ?? null,
    domainCount: Array.isArray(manifest?.repository?.domains) ? manifest.repository.domains.length : 0,
    extractedRepositoryCount,
    dependencyEdgeCount: Array.isArray(manifest?.dependencyEvidence) ? manifest.dependencyEvidence.length : 0,
    violationCount: violations.length,
    violations,
  };
}

export function runCli(argv = process.argv.slice(2)) {
  const options = parseArgs(argv);
  const report = validateRepositoryClassification(options.root, options.manifest);

  if (report.status === "PASS" && options.writeReport) {
    const reportPath = path.isAbsolute(options.writeReport)
      ? options.writeReport
      : path.join(options.root, options.writeReport);
    writeReportAtomically(reportPath, report);
  }

  if (options.json) {
    process.stdout.write(`${JSON.stringify(report, null, 2)}\n`);
  } else if (report.status === "PASS") {
    process.stdout.write(
      `PASS: Repository classification validated (${report.repositorySlug}, family=${report.productFamily}, confidence=${report.confidence}, ${report.extractedRepositoryCount} extracted repos, ${report.dependencyEdgeCount} dependency edges, 0 violations).\n`,
    );
  } else {
    process.stderr.write(
      `FAIL: Repository classification validation failed with ${report.violationCount} violation(s):\n`,
    );
    for (const v of report.violations) {
      process.stderr.write(`  - [${v.code}] ${v.message}\n`);
    }
  }

  return report.status === "PASS" ? 0 : 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  try {
    process.exitCode = runCli(process.argv.slice(2));
  } catch (err) {
    process.stderr.write(`ERROR: ${err.message}\n`);
    process.exitCode = 1;
  }
}
