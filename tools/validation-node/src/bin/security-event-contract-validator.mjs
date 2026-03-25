import path from "node:path";
import { fileExists, readText, resolveRoot } from "../lib/io.mjs";
import { parseYamlObject } from "../lib/yaml-utils.mjs";

const PAYLOAD_FIELD_PATTERN = /payload\.put\(\s*"([^"]+)"\s*,/g;
const EVENT_TYPE_PATTERN = /payload\.put\(\s*"eventType"\s*,\s*"([^"]+)"\s*\)/;
const LOG_MARKER_PATTERN = /siem\.secret\.rotation/;

function extractPayloadFields(content) {
  const fields = new Set();
  for (const match of content.matchAll(PAYLOAD_FIELD_PATTERN)) {
    fields.add(match[1]);
  }
  return fields;
}

function extractEventType(content) {
  const match = content.match(EVENT_TYPE_PATTERN);
  return match ? match[1] : null;
}

export function validateSecurityEventContracts(rootPath, manifestPath) {
  const issues = [];
  const manifestFile = path.join(rootPath, manifestPath);
  if (!fileExists(manifestFile)) {
    return [`${manifestPath}: unable to parse YAML manifest`];
  }

  let manifest;
  try {
    manifest = parseYamlObject(readText(manifestFile));
  } catch (error) {
    return [`${manifestPath}: unable to parse YAML manifest (${error})`];
  }
  if (!manifest || typeof manifest !== "object") {
    return [`${manifestPath}: unable to parse YAML manifest`];
  }

  if (!Array.isArray(manifest.contracts)) {
    return [`${manifestPath}: missing 'contracts' array`];
  }

  for (const entry of manifest.contracts) {
    if (!entry || typeof entry !== "object") {
      issues.push(`${manifestPath}: invalid contract entry (expected object)`);
      continue;
    }

    const contractId = String(entry.contractId ?? "unknown-contract");
    const producerPayloadFile = entry.producerPayloadFile;
    const expectedEventType = entry.eventType;
    const requiredFields = Array.isArray(entry.requiredFields) ? entry.requiredFields : null;
    const forbiddenFields = Array.isArray(entry.forbiddenFields) ? entry.forbiddenFields : null;

    if (typeof producerPayloadFile !== "string" || !producerPayloadFile) {
      issues.push(`${contractId}: producerPayloadFile must be a non-empty string`);
      continue;
    }
    if (typeof expectedEventType !== "string" || !expectedEventType) {
      issues.push(`${contractId}: eventType must be a non-empty string`);
      continue;
    }
    if (!requiredFields) {
      issues.push(`${contractId}: requiredFields must be an array`);
      continue;
    }
    if (!forbiddenFields) {
      issues.push(`${contractId}: forbiddenFields must be an array`);
      continue;
    }

    const producerFile = path.join(rootPath, producerPayloadFile);
    if (!fileExists(producerFile)) {
      issues.push(`${contractId}: producer file not found: ${producerPayloadFile}`);
      continue;
    }

    const content = readText(producerFile);
    const payloadFields = extractPayloadFields(content);
    const actualEventType = extractEventType(content);
    if (actualEventType !== expectedEventType) {
      issues.push(
        `${contractId}: eventType mismatch (expected '${expectedEventType}', actual '${actualEventType}')`
      );
    }

    for (const field of requiredFields) {
      if (typeof field === "string" && !payloadFields.has(field)) {
        issues.push(`${contractId}: missing required payload field '${field}'`);
      }
    }
    for (const field of forbiddenFields) {
      if (typeof field === "string" && payloadFields.has(field)) {
        issues.push(`${contractId}: forbidden payload field detected '${field}'`);
      }
    }
    if (!LOG_MARKER_PATTERN.test(content)) {
      issues.push(`${contractId}: missing SIEM log marker 'siem.secret.rotation'`);
    }
  }

  return issues;
}

function parseArgs(argv) {
  const args = {
    root: ".",
    manifest: "api/contracts/security-event-contracts.yaml"
  };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    } else if (argv[i] === "--manifest" && argv[i + 1]) {
      args.manifest = argv[++i];
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const { root, manifest } = parseArgs(argv);
  const issues = validateSecurityEventContracts(resolveRoot(root), manifest);
  if (issues.length > 0) {
    console.log("Security event contract validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("Security event contract validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
