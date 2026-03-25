import fs from "node:fs";
import path from "node:path";
import { readJson } from "../lib/io.mjs";

export function collectIssues(artifactsDir) {
  const issues = [];
  if (!fs.existsSync(artifactsDir) || !fs.statSync(artifactsDir).isDirectory()) {
    return [`Artifacts directory does not exist: ${artifactsDir}`];
  }

  const files = fs.readdirSync(artifactsDir);
  const provenanceFiles = files.filter((name) => name.endsWith(".provenance.json")).sort();
  if (provenanceFiles.length === 0) {
    return [`No provenance artifacts found in ${artifactsDir}`];
  }

  for (const provenanceName of provenanceFiles) {
    const prefix = provenanceName.slice(0, -".provenance.json".length);
    const required = [
      `${prefix}.sbom.cdx.json`,
      `${prefix}.artifact.sig`,
      `${prefix}.sbom.sig`,
      `${prefix}.provenance.sig`
    ];

    for (const req of required) {
      const full = path.join(artifactsDir, req);
      if (!fs.existsSync(full)) {
        issues.push(`Missing required artifact: ${full}`);
      } else if (fs.statSync(full).size === 0) {
        issues.push(`Required artifact is empty: ${full}`);
      }
    }

    const provenancePath = path.join(artifactsDir, provenanceName);
    const provenance = readJson(provenancePath);
    if (provenance.schemaVersion !== "1.0") {
      issues.push(`${provenancePath}: schemaVersion must be '1.0'`);
    }
    const artifact = provenance.artifact || {};
    if (!artifact.path) {
      issues.push(`${provenancePath}: artifact.path is required`);
    }
    if (!artifact.sha256) {
      issues.push(`${provenancePath}: artifact.sha256 is required`);
    }

    const build = provenance.build || {};
    if (!build.commit) {
      issues.push(`${provenancePath}: build.commit is required`);
    }
    if (!build.workflow) {
      issues.push(`${provenancePath}: build.workflow is required`);
    }
    if (!provenance.generatedAt) {
      issues.push(`${provenancePath}: generatedAt is required`);
    }

    const sbomPath = path.join(artifactsDir, `${prefix}.sbom.cdx.json`);
    if (fs.existsSync(sbomPath)) {
      const sbom = readJson(sbomPath);
      if (sbom.bomFormat !== "CycloneDX") {
        issues.push(`${sbomPath}: bomFormat must be CycloneDX`);
      }
      if (!Array.isArray(sbom.components) || sbom.components.length === 0) {
        issues.push(`${sbomPath}: components list must not be empty`);
      }
    }
  }

  return issues;
}

function parseArgs(argv) {
  const args = { artifactsDir: "build/reports/supply-chain" };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--artifacts-dir" && argv[i + 1]) {
      args.artifactsDir = argv[++i];
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const { artifactsDir } = parseArgs(argv);
  const resolved = path.resolve(process.cwd(), artifactsDir);
  const issues = collectIssues(resolved);
  if (issues.length > 0) {
    console.log("Supply-chain baseline validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("Supply-chain baseline validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}

