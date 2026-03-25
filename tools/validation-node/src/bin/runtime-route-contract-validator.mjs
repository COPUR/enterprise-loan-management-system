import path from "node:path";
import { URL } from "node:url";
import { fileExists, readText, resolveRoot } from "../lib/io.mjs";
import { parseYamlObject } from "../lib/yaml-utils.mjs";

const HTTP_METHODS = new Set(["get", "post", "put", "patch", "delete", "head", "options", "trace"]);
const MAPPING_TO_METHOD = {
  GetMapping: "GET",
  PostMapping: "POST",
  PutMapping: "PUT",
  PatchMapping: "PATCH",
  DeleteMapping: "DELETE"
};
const CLASS_REQUEST_MAPPING_PATTERN = /@RequestMapping\s*(?:\((?<args>.*?)\))?/gs;
const METHOD_MAPPING_PATTERN = /@(?<annotation>GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping)\s*(?:\((?<args>.*?)\))?/gs;
const PARAMETER_PATH_PATTERN = /(?:path|value)\s*=\s*"([^"]+)"/;
const POSITIONAL_PATH_PATTERN = /^\s*"([^"]+)"/;
const ANY_LITERAL_PATTERN = /"([^"]+)"/;
const TEMPLATE_PATTERN = /\{[^{}]+\}/g;

export function normalizePath(value) {
  if (!value) {
    return "";
  }
  let normalized = String(value).trim();
  if (!normalized.startsWith("/")) {
    normalized = `/${normalized}`;
  }
  while (normalized.includes("//")) {
    normalized = normalized.replaceAll("//", "/");
  }
  if (normalized.length > 1 && normalized.endsWith("/")) {
    normalized = normalized.slice(0, -1);
  }
  return normalized;
}

export function canonicalPath(value) {
  return normalizePath(value).replace(TEMPLATE_PATTERN, "{}");
}

export function extractPathArgument(args) {
  if (!args) {
    return "";
  }
  const named = args.match(PARAMETER_PATH_PATTERN);
  if (named) {
    return named[1];
  }
  const positional = args.match(POSITIONAL_PATH_PATTERN);
  if (positional) {
    return positional[1];
  }
  const fallback = args.match(ANY_LITERAL_PATTERN);
  return fallback ? fallback[1] : "";
}

export function classLevelBasePath(content) {
  const classIndex = content.indexOf("class ");
  const preClass = classIndex < 0 ? content : content.slice(0, classIndex);
  const mappings = Array.from(preClass.matchAll(CLASS_REQUEST_MAPPING_PATTERN));
  if (mappings.length === 0) {
    return "";
  }
  const args = mappings[mappings.length - 1]?.groups?.args;
  return normalizePath(extractPathArgument(args));
}

export function parseControllerOperations(controllerFile) {
  const content = readText(controllerFile);
  const base = classLevelBasePath(content);
  const operations = new Set();

  for (const match of content.matchAll(METHOD_MAPPING_PATTERN)) {
    const annotation = match?.groups?.annotation;
    const method = MAPPING_TO_METHOD[annotation];
    if (!method) {
      continue;
    }
    const subPath = normalizePath(extractPathArgument(match?.groups?.args));
    const fullPath = subPath ? normalizePath(`${base}/${subPath}`) : (base || "/");
    operations.add(`${method} ${canonicalPath(fullPath)}`);
  }
  return operations;
}

function serverBasePaths(spec) {
  const servers = spec?.servers;
  if (!Array.isArray(servers)) {
    return [""];
  }
  const parsed = [];
  for (const server of servers) {
    const url = server?.url;
    if (typeof url !== "string" || !url.trim()) {
      continue;
    }
    try {
      const parsedUrl = new URL(url, "https://placeholder.local");
      parsed.push(normalizePath(parsedUrl.pathname));
    } catch {
      // ignore invalid server URL; route-level checks will still run with empty base path.
    }
  }
  return parsed.length > 0 ? parsed : [""];
}

export function parseSpecOperations(spec) {
  const paths = spec?.paths;
  if (!paths || typeof paths !== "object") {
    return new Set();
  }

  const operations = new Set();
  const basePaths = serverBasePaths(spec);
  for (const [routePath, pathItem] of Object.entries(paths)) {
    if (typeof routePath !== "string" || !pathItem || typeof pathItem !== "object") {
      continue;
    }
    for (const [method, operation] of Object.entries(pathItem)) {
      if (!HTTP_METHODS.has(String(method).toLowerCase())) {
        continue;
      }
      if (!operation || typeof operation !== "object") {
        continue;
      }
      for (const basePath of basePaths) {
        const fullPath = normalizePath(`${basePath}/${routePath}`);
        operations.add(`${String(method).toUpperCase()} ${canonicalPath(fullPath)}`);
      }
    }
  }
  return operations;
}

export function shouldInclude(operation, prefixes) {
  const [, operationPath] = operation.split(" ", 2);
  const normalizedPrefixes = Array.isArray(prefixes)
    ? prefixes.filter((prefix) => typeof prefix === "string").map((prefix) => canonicalPath(prefix))
    : [];
  if (normalizedPrefixes.length === 0) {
    return true;
  }
  return normalizedPrefixes.some((prefix) => operationPath.startsWith(prefix));
}

export function validateManifest(rootPath, manifestPath) {
  const issues = [];
  const manifestFile = path.join(rootPath, manifestPath);
  if (!fileExists(manifestFile)) {
    return [`${manifestPath}: manifest file not found`];
  }

  let manifest;
  try {
    manifest = parseYamlObject(readText(manifestFile));
  } catch (error) {
    return [`${manifestPath}: unable to parse YAML (${error})`];
  }
  if (!manifest || typeof manifest !== "object") {
    return [`${manifestPath}: invalid YAML object`];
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
    const specRel = entry.openApiSpec;
    const controllers = entry.controllerFiles;
    const includePrefixes = Array.isArray(entry.includePrefixes) ? entry.includePrefixes : [];

    if (typeof specRel !== "string" || !specRel) {
      issues.push(`${contractId}: openApiSpec must be a non-empty string`);
      continue;
    }
    if (!Array.isArray(controllers) || controllers.length === 0) {
      issues.push(`${contractId}: controllerFiles must be a non-empty array`);
      continue;
    }

    const specPath = path.join(rootPath, specRel);
    if (!fileExists(specPath)) {
      issues.push(`${contractId}: OpenAPI spec not found: ${specRel}`);
      continue;
    }

    let specDoc;
    try {
      specDoc = parseYamlObject(readText(specPath));
    } catch (error) {
      issues.push(`${contractId}: unable to parse OpenAPI spec ${specRel}: ${error}`);
      continue;
    }
    if (!specDoc || typeof specDoc !== "object") {
      issues.push(`${contractId}: OpenAPI spec has invalid structure: ${specRel}`);
      continue;
    }

    const specOperations = parseSpecOperations(specDoc);
    if (specOperations.size === 0) {
      issues.push(`${contractId}: no operations found in OpenAPI spec ${specRel}`);
      continue;
    }

    const runtimeOperations = new Set();
    for (const controllerRel of controllers) {
      if (typeof controllerRel !== "string" || !controllerRel) {
        issues.push(`${contractId}: controller file path must be a string`);
        continue;
      }
      const controllerPath = path.join(rootPath, controllerRel);
      if (!fileExists(controllerPath)) {
        issues.push(`${contractId}: controller file not found: ${controllerRel}`);
        continue;
      }
      for (const operation of parseControllerOperations(controllerPath)) {
        runtimeOperations.add(operation);
      }
    }

    const filtered = Array.from(runtimeOperations).filter((operation) => shouldInclude(operation, includePrefixes));
    filtered.sort();
    for (const operation of filtered) {
      if (!specOperations.has(operation)) {
        issues.push(
          `${contractId}: undocumented runtime operation '${operation}' (missing in ${specRel})`
        );
      }
    }
  }

  return issues;
}

function parseArgs(argv) {
  const args = {
    root: ".",
    manifest: "api/contracts/runtime-route-contracts.yaml"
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
  const args = parseArgs(argv);
  const issues = validateManifest(resolveRoot(args.root), args.manifest);
  if (issues.length > 0) {
    console.log("Runtime route contract validation failed:");
    issues.forEach((issue) => console.log(` - ${issue}`));
    return 1;
  }
  console.log("Runtime route contract validation passed.");
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
