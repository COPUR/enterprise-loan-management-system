import path from "node:path";
import { fileExists, readText, resolveRoot } from "../lib/io.mjs";
import { parseYamlObject } from "../lib/yaml-utils.mjs";

export function loadYaml(filePath) {
  if (!fileExists(filePath)) {
    return null;
  }
  const parsed = parseYamlObject(readText(filePath));
  return parsed && typeof parsed === "object" ? parsed : null;
}

export function resolveParameterName(parameter, componentsParameters) {
  const ref = parameter?.$ref;
  if (typeof ref === "string" && ref.startsWith("#/components/parameters/")) {
    const key = ref.split("/").pop();
    const resolved = componentsParameters?.[key];
    if (resolved && typeof resolved === "object" && resolved.name) {
      return String(resolved.name);
    }
    return null;
  }
  return parameter?.name ? String(parameter.name) : null;
}

export function extractResponseSchemaRef(response) {
  const schema = response?.content?.["application/json"]?.schema;
  if (!schema || typeof schema !== "object") {
    return null;
  }
  return schema.$ref ? String(schema.$ref) : null;
}

export function schemaProperties(spec, schemaRef) {
  if (!schemaRef?.startsWith("#/components/schemas/")) {
    return {};
  }
  const schemaName = schemaRef.split("/").pop();
  const schema = spec?.components?.schemas?.[schemaName];
  const properties = schema?.properties;
  return properties && typeof properties === "object" ? properties : {};
}

export function validateContractManifest(rootPath, manifestPath) {
  const issues = [];
  const manifestFile = path.join(rootPath, manifestPath);
  const manifest = loadYaml(manifestFile);
  if (!manifest) {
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
    const providerSpecPath = entry.providerSpec;
    const operation = entry.operation;
    const expected = entry.expected;

    if (typeof providerSpecPath !== "string") {
      issues.push(`${contractId}: providerSpec must be a string path`);
      continue;
    }
    if (!operation || typeof operation !== "object") {
      issues.push(`${contractId}: operation block is required`);
      continue;
    }
    if (!expected || typeof expected !== "object") {
      issues.push(`${contractId}: expected block is required`);
      continue;
    }

    const providerSpec = loadYaml(path.join(rootPath, providerSpecPath));
    if (!providerSpec) {
      issues.push(`${contractId}: unable to parse provider spec '${providerSpecPath}'`);
      continue;
    }

    const method = String(operation.method ?? "").toLowerCase();
    const opPath = String(operation.path ?? "");
    const pathItem = providerSpec?.paths?.[opPath];
    if (!providerSpec?.paths || typeof providerSpec.paths !== "object") {
      issues.push(`${contractId}: provider spec '${providerSpecPath}' missing paths`);
      continue;
    }
    if (!pathItem || typeof pathItem !== "object" || !pathItem[method] || typeof pathItem[method] !== "object") {
      issues.push(`${contractId}: operation not found: ${method.toUpperCase()} ${opPath}`);
      continue;
    }

    const operationDef = pathItem[method];
    const successStatus = String(expected.successStatus ?? "200");
    const expectedSchemaRef = String(expected.responseSchemaRef ?? "");
    const requiredParameters = Array.isArray(expected.requiredParameters) ? expected.requiredParameters : [];
    const requiredResponseFields = Array.isArray(expected.requiredResponseFields) ? expected.requiredResponseFields : [];

    const responses = operationDef.responses;
    if (!responses || typeof responses !== "object") {
      issues.push(`${contractId}: invalid responses object for ${method.toUpperCase()} ${opPath}`);
      continue;
    }
    const successResponse = responses[successStatus];
    if (!successResponse || typeof successResponse !== "object") {
      issues.push(`${contractId}: success response '${successStatus}' missing for ${method.toUpperCase()} ${opPath}`);
      continue;
    }

    const actualSchemaRef = extractResponseSchemaRef(successResponse);
    if (expectedSchemaRef && actualSchemaRef !== expectedSchemaRef) {
      issues.push(
        `${contractId}: response schema mismatch for ${method.toUpperCase()} ${opPath} `
        + `(expected ${expectedSchemaRef}, actual ${actualSchemaRef})`
      );
    }

    const componentParameters = providerSpec?.components?.parameters
      && typeof providerSpec.components.parameters === "object"
      ? providerSpec.components.parameters
      : {};

    const seenParameters = new Set();
    const parameters = Array.isArray(operationDef.parameters) ? operationDef.parameters : [];
    for (const param of parameters) {
      if (!param || typeof param !== "object") {
        continue;
      }
      const name = resolveParameterName(param, componentParameters);
      if (name) {
        seenParameters.add(name);
      }
    }

    for (const requiredName of requiredParameters) {
      if (typeof requiredName !== "string") {
        continue;
      }
      if (!seenParameters.has(requiredName)) {
        issues.push(`${contractId}: missing required parameter '${requiredName}' on ${method.toUpperCase()} ${opPath}`);
      }
    }

    if (expectedSchemaRef) {
      const properties = schemaProperties(providerSpec, expectedSchemaRef);
      for (const field of requiredResponseFields) {
        if (typeof field !== "string") {
          continue;
        }
        if (!(field in properties)) {
          issues.push(`${contractId}: missing required response field '${field}' in ${expectedSchemaRef}`);
        }
      }
    }
  }
  return issues;
}

function parseArgs(argv) {
  const args = {
    root: ".",
    manifest: "api/contracts/consumer-provider-core.yaml"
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
  const issues = validateContractManifest(resolveRoot(root), manifest);
  if (issues.length > 0) {
    console.log("Provider/consumer contract validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("Provider/consumer contract validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
