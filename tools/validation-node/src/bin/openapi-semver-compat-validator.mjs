import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileExists, readText, resolveRoot } from "../lib/io.mjs";
import { parseYamlObject } from "../lib/yaml-utils.mjs";

const HTTP_METHODS = new Set(["get", "post", "put", "patch", "delete", "head", "options", "trace"]);
const VERSIONED_PATH_PATTERN = /^\/api\/v\d+(\/|$)/;
const ENFORCED_CONTEXT_SPECS = new Set([
  "api/openapi/customer-context.yaml",
  "api/openapi/loan-context.yaml",
  "api/openapi/payment-context.yaml",
  "api/openapi/risk-context.yaml",
  "api/openapi/compliance-context.yaml"
]);
const ENFORCED_INTERACTION_ID_SPECS = new Set([
  ...ENFORCED_CONTEXT_SPECS,
  "api/openapi/atm-directory-service.yaml",
  "api/openapi/banking-metadata-service.yaml",
  "api/openapi/business-financial-data-service.yaml",
  "api/openapi/confirmation-of-payee-service.yaml",
  "api/openapi/consent-authorization-service.yaml",
  "api/openapi/open-products-service.yaml",
  "api/openapi/personal-financial-data-service.yaml"
]);
const ENFORCED_ERROR_SPECS = new Set([
  ...ENFORCED_CONTEXT_SPECS,
  "api/openapi/atm-directory-service.yaml",
  "api/openapi/banking-metadata-service.yaml",
  "api/openapi/confirmation-of-payee-service.yaml",
  "api/openapi/consent-authorization-service.yaml",
  "api/openapi/open-products-service.yaml",
  "api/openapi/personal-financial-data-service.yaml",
  "api/openapi/business-financial-data-service.yaml"
]);
const ENFORCED_PAGINATION_SPECS = new Set([
  "api/openapi/personal-financial-data-service.yaml",
  "api/openapi/business-financial-data-service.yaml",
  "api/openapi/banking-metadata-service.yaml"
]);

export function runGit(args, cwdPath) {
  const result = spawnSync("git", args, {
    cwd: cwdPath,
    encoding: "utf8"
  });
  if (result.status !== 0) {
    const stderr = result.stderr?.trim() || "unknown git error";
    throw new Error(`git ${args.join(" ")} failed: ${stderr}`);
  }
  return result.stdout ?? "";
}

export function resolveBaseSha(rootPath) {
  if (process.env.GITHUB_BASE_SHA) {
    return process.env.GITHUB_BASE_SHA;
  }
  try {
    return runGit(["rev-parse", "HEAD~1"], rootPath).trim();
  } catch {
    return runGit(["rev-parse", "HEAD"], rootPath).trim();
  }
}

export function resolveHeadSha(rootPath) {
  if (process.env.GITHUB_SHA) {
    return process.env.GITHUB_SHA;
  }
  return runGit(["rev-parse", "HEAD"], rootPath).trim();
}

export function changedOpenApiSpecs(rootPath, baseSha, headSha) {
  const output = runGit(
    ["diff", "--name-status", `${baseSha}..${headSha}`, "--", "api/openapi/*.yaml", "api/openapi/*.yml"],
    rootPath
  );
  const changes = [];
  for (const line of output.split(/\r?\n/)) {
    const raw = line.trim();
    if (!raw) {
      continue;
    }
    const parts = raw.split("\t");
    const status = parts[0];
    if (status.startsWith("R") && parts.length >= 3) {
      changes.push({ status: "R", oldPath: parts[1], path: parts[2] });
    } else if (status && parts.length >= 2) {
      changes.push({ status: status[0], path: parts[1], oldPath: null });
    }
  }
  return changes;
}

export function loadYamlFromGit(rootPath, sha, filePath) {
  try {
    const content = runGit(["show", `${sha}:${filePath}`], rootPath);
    if (!content.trim()) {
      return null;
    }
    return parseYamlObject(content);
  } catch {
    return null;
  }
}

export function loadYamlFromFs(rootPath, filePath) {
  const absolute = path.join(rootPath, filePath);
  if (!fileExists(absolute)) {
    return null;
  }
  return parseYamlObject(readText(absolute));
}

export function major(version) {
  if (!version) {
    return null;
  }
  const first = String(version).split(".", 1)[0];
  return /^\d+$/.test(first) ? Number.parseInt(first, 10) : null;
}

export function specVersion(spec) {
  return spec?.info?.version !== undefined ? String(spec.info.version) : null;
}

export function collectOperations(spec) {
  const operations = new Set();
  if (!spec?.paths || typeof spec.paths !== "object") {
    return operations;
  }
  for (const [routePath, pathItem] of Object.entries(spec.paths)) {
    if (typeof routePath !== "string" || !pathItem || typeof pathItem !== "object") {
      continue;
    }
    for (const [method] of Object.entries(pathItem)) {
      if (HTTP_METHODS.has(String(method).toLowerCase())) {
        operations.add(`${String(method).toLowerCase()} ${routePath}`);
      }
    }
  }
  return operations;
}

function normalizePropSignature(prop) {
  if (!prop || typeof prop !== "object") {
    return "unknown";
  }
  if (prop.$ref) {
    return `ref:${prop.$ref}`;
  }
  const type = prop.type ?? "any";
  const format = prop.format ?? "";
  const enumPart = Array.isArray(prop.enum) ? `:enum=${prop.enum.join(",")}` : "";
  return `${type}:${format}${enumPart}`;
}

function collectComponentProperties(spec) {
  const output = {};
  const schemas = spec?.components?.schemas;
  if (!schemas || typeof schemas !== "object") {
    return output;
  }
  for (const [schemaName, schemaDef] of Object.entries(schemas)) {
    if (!schemaDef || typeof schemaDef !== "object") {
      continue;
    }
    const properties = schemaDef.properties;
    if (!properties || typeof properties !== "object") {
      continue;
    }
    output[schemaName] = {};
    for (const [propName, propDef] of Object.entries(properties)) {
      output[schemaName][propName] = normalizePropSignature(propDef);
    }
  }
  return output;
}

export function breakingIssues(oldSpec, newSpec) {
  const issues = [];
  const oldOps = collectOperations(oldSpec);
  const newOps = collectOperations(newSpec);
  const removedOps = Array.from(oldOps).filter((operation) => !newOps.has(operation)).sort();
  removedOps.forEach((operation) => issues.push(`removed operation: ${operation}`));

  const oldProps = collectComponentProperties(oldSpec);
  const newProps = collectComponentProperties(newSpec);
  for (const [schemaName, properties] of Object.entries(oldProps)) {
    const newSchemaProps = newProps[schemaName] ?? {};
    for (const [propName, oldSig] of Object.entries(properties)) {
      if (!(propName in newSchemaProps)) {
        issues.push(`removed schema property: ${schemaName}.${propName}`);
        continue;
      }
      const newSig = newSchemaProps[propName];
      if (newSig !== oldSig) {
        issues.push(`changed schema property type: ${schemaName}.${propName} (${oldSig} -> ${newSig})`);
      }
    }
  }
  return issues;
}

export function versionPathIssues(filePath, spec) {
  if (!ENFORCED_CONTEXT_SPECS.has(filePath) || !spec) {
    return [];
  }
  if (!spec.paths || typeof spec.paths !== "object") {
    return [`${filePath}: missing or invalid paths object`];
  }
  const issues = [];
  for (const apiPath of Object.keys(spec.paths)) {
    if (typeof apiPath !== "string") {
      continue;
    }
    if (!VERSIONED_PATH_PATTERN.test(apiPath)) {
      issues.push(`${filePath}: unversioned path '${apiPath}' (expected /api/vN/...)`);
    }
  }
  return issues;
}

export function interactionIdHeaderIssues(filePath, spec) {
  if (!ENFORCED_INTERACTION_ID_SPECS.has(filePath) || !spec?.paths || typeof spec.paths !== "object") {
    return [];
  }
  const issues = [];
  for (const [apiPath, pathItem] of Object.entries(spec.paths)) {
    if (!pathItem || typeof pathItem !== "object") {
      continue;
    }
    for (const [method, operation] of Object.entries(pathItem)) {
      const lower = String(method).toLowerCase();
      if (!HTTP_METHODS.has(lower) || !operation || typeof operation !== "object") {
        continue;
      }
      if (!operation.security) {
        continue;
      }
      if (!Array.isArray(operation.parameters)) {
        issues.push(`${filePath}:${String(method).toUpperCase()} ${apiPath} secured operation has invalid parameters object`);
        continue;
      }
      let hasInteractionId = false;
      for (const param of operation.parameters) {
        if (!param || typeof param !== "object") {
          continue;
        }
        const ref = String(param.$ref ?? "");
        const name = String(param.name ?? "");
        if (ref.endsWith("/InteractionId") || name.toLowerCase() === "x-fapi-interaction-id") {
          hasInteractionId = true;
          break;
        }
      }
      if (!hasInteractionId) {
        issues.push(`${filePath}:${String(method).toUpperCase()} ${apiPath} missing required X-FAPI-Interaction-ID parameter`);
      }
    }
  }
  return issues;
}

function hasJsonContent(response) {
  return Boolean(response?.content && typeof response.content === "object" && response.content["application/json"]);
}

function isErrorResponseRef(response) {
  const ref = response?.content?.["application/json"]?.schema?.$ref;
  return typeof ref === "string" && ref.endsWith("/ErrorResponse");
}

export function errorResponseIssues(filePath, spec) {
  if (!ENFORCED_ERROR_SPECS.has(filePath) || !spec) {
    return [];
  }
  const issues = [];
  const errorSchema = spec?.components?.schemas?.ErrorResponse;
  if (!errorSchema || typeof errorSchema !== "object") {
    issues.push(`${filePath}: missing components.schemas.ErrorResponse`);
    return issues;
  }
  if (!Array.isArray(errorSchema.required)) {
    issues.push(`${filePath}: ErrorResponse.required must include code,message,interactionId,timestamp`);
  } else {
    for (const field of ["code", "message", "interactionId", "timestamp"]) {
      if (!errorSchema.required.includes(field)) {
        issues.push(`${filePath}: ErrorResponse.required missing '${field}'`);
      }
    }
  }

  if (!spec.paths || typeof spec.paths !== "object") {
    return issues;
  }
  for (const [apiPath, pathItem] of Object.entries(spec.paths)) {
    if (!pathItem || typeof pathItem !== "object") {
      continue;
    }
    for (const [method, operation] of Object.entries(pathItem)) {
      const lower = String(method).toLowerCase();
      if (!HTTP_METHODS.has(lower) || !operation || typeof operation !== "object") {
        continue;
      }
      const responses = operation.responses;
      if (!responses || typeof responses !== "object") {
        continue;
      }
      if (operation.security) {
        const unauthorized = responses["401"];
        if (!isErrorResponseRef(unauthorized)) {
          issues.push(`${filePath}:${String(method).toUpperCase()} ${apiPath} secured operation missing 401 ErrorResponse payload`);
        }
      }
      for (const [statusCode, response] of Object.entries(responses)) {
        if (!(String(statusCode).startsWith("4") || String(statusCode).startsWith("5"))) {
          continue;
        }
        if (!hasJsonContent(response)) {
          continue;
        }
        if (!isErrorResponseRef(response)) {
          issues.push(`${filePath}:${String(method).toUpperCase()} ${apiPath} response ${statusCode} must reference ErrorResponse`);
        }
      }
    }
  }
  return issues;
}

function extractResponseSchemaRef(response) {
  const ref = response?.content?.["application/json"]?.schema?.$ref;
  return ref ? String(ref) : null;
}

export function paginationIssues(filePath, spec) {
  if (!ENFORCED_PAGINATION_SPECS.has(filePath) || !spec?.paths || typeof spec.paths !== "object") {
    return [];
  }
  const issues = [];
  const schemas = spec?.components?.schemas && typeof spec.components.schemas === "object"
    ? spec.components.schemas
    : {};
  for (const [apiPath, pathItem] of Object.entries(spec.paths)) {
    if (!pathItem || typeof pathItem !== "object") {
      continue;
    }
    const operation = pathItem.get;
    if (!operation || typeof operation !== "object") {
      continue;
    }
    const params = Array.isArray(operation.parameters) ? operation.parameters : [];
    const refValues = params
      .filter((param) => param && typeof param === "object")
      .map((param) => String(param.$ref ?? ""));
    const hasPage = refValues.some((ref) => ref.endsWith("/Page"));
    const hasPageSize = refValues.some((ref) => ref.endsWith("/PageSize"));
    if (!hasPage && !hasPageSize) {
      continue;
    }
    if (!hasPage) {
      issues.push(`${filePath}:GET ${apiPath} missing Page query parameter`);
    }
    if (!hasPageSize) {
      issues.push(`${filePath}:GET ${apiPath} missing PageSize query parameter`);
    }
    const schemaRef = extractResponseSchemaRef(operation?.responses?.["200"]);
    if (!schemaRef) {
      continue;
    }
    const schemaName = schemaRef.split("/").pop();
    const responseSchema = schemas[schemaName];
    if (!responseSchema || typeof responseSchema !== "object") {
      continue;
    }
    const meta = responseSchema?.properties?.Meta;
    if (!meta || typeof meta !== "object") {
      issues.push(`${filePath}:GET ${apiPath} response schema missing Meta object`);
      continue;
    }
    const metaProps = meta.properties;
    if (!metaProps || typeof metaProps !== "object") {
      issues.push(`${filePath}:GET ${apiPath} response schema missing Meta properties`);
      continue;
    }
    for (const field of ["Page", "PageSize", "TotalPages"]) {
      if (!(field in metaProps)) {
        issues.push(`${filePath}:GET ${apiPath} response schema missing Meta.${field}`);
      }
    }
  }
  return issues;
}

export function validate(rootPath, baseSha, headSha) {
  const issues = [];
  for (const change of changedOpenApiSpecs(rootPath, baseSha, headSha)) {
    if (change.status === "D") {
      issues.push(`${change.path}: deleting an OpenAPI contract is treated as breaking`);
      continue;
    }
    const newSpec = loadYamlFromFs(rootPath, change.path);
    if (!newSpec) {
      issues.push(`${change.path}: unable to parse current OpenAPI document`);
      continue;
    }

    issues.push(...versionPathIssues(change.path, newSpec));
    issues.push(...interactionIdHeaderIssues(change.path, newSpec));
    issues.push(...errorResponseIssues(change.path, newSpec));
    issues.push(...paginationIssues(change.path, newSpec));

    if (change.status === "A") {
      continue;
    }
    const oldPath = change.oldPath || change.path;
    const oldSpec = loadYamlFromGit(rootPath, baseSha, oldPath);
    if (!oldSpec) {
      issues.push(`${change.path}: previous OpenAPI document not found at ${baseSha}:${oldPath}`);
      continue;
    }

    const breaking = breakingIssues(oldSpec, newSpec);
    if (breaking.length === 0) {
      continue;
    }
    const oldMajor = major(specVersion(oldSpec));
    const newMajor = major(specVersion(newSpec));
    if (oldMajor === null || newMajor === null) {
      issues.push(
        `${change.path}: breaking changes detected but semver version is invalid `
        + `(old=${JSON.stringify(specVersion(oldSpec))}, new=${JSON.stringify(specVersion(newSpec))})`
      );
      breaking.forEach((issue) => issues.push(`${change.path}: ${issue}`));
      continue;
    }
    if (newMajor <= oldMajor) {
      issues.push(
        `${change.path}: breaking changes detected without major version bump `
        + `(old=${specVersion(oldSpec)}, new=${specVersion(newSpec)})`
      );
      breaking.forEach((issue) => issues.push(`${change.path}: ${issue}`));
    }
  }
  return issues;
}

function parseArgs(argv) {
  const args = { root: ".", baseSha: null, headSha: null };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    } else if (argv[i] === "--base-sha" && argv[i + 1]) {
      args.baseSha = argv[++i];
    } else if (argv[i] === "--head-sha" && argv[i + 1]) {
      args.headSha = argv[++i];
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const args = parseArgs(argv);
  const root = resolveRoot(args.root);
  const baseSha = args.baseSha || resolveBaseSha(root);
  const headSha = args.headSha || resolveHeadSha(root);
  const issues = validate(root, baseSha, headSha);
  if (issues.length > 0) {
    console.log("OpenAPI semver compatibility validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("OpenAPI semver compatibility validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
