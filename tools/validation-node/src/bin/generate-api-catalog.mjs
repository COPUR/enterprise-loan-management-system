import path from "node:path";
import { URL } from "node:url";
import fs from "node:fs";
import { fileExists, readText, resolveRoot, writeText } from "../lib/io.mjs";
import { parseYamlObject } from "../lib/yaml-utils.mjs";

const HTTP_METHODS = ["get", "post", "put", "patch", "delete", "head", "options", "trace"];

export function normalizePath(value) {
  if (!value) {
    return "";
  }
  let normalized = String(value);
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

export function serverBasePath(spec) {
  const servers = spec?.servers;
  if (!Array.isArray(servers)) {
    return "";
  }
  for (const server of servers) {
    const url = server?.url;
    if (typeof url !== "string" || !url.trim()) {
      continue;
    }
    try {
      return normalizePath(new URL(url, "https://placeholder.local").pathname);
    } catch {
      return "";
    }
  }
  return "";
}

export function firstServerUrl(spec) {
  const url = spec?.servers?.[0]?.url;
  return typeof url === "string" && url.trim() ? url.trim() : "-";
}

function securityKeys(security) {
  if (!Array.isArray(security)) {
    return [];
  }
  const values = new Set();
  for (const item of security) {
    if (!item || typeof item !== "object") {
      continue;
    }
    Object.keys(item).forEach((key) => values.add(key));
  }
  return Array.from(values).sort();
}

function effectiveSecurity(operation, globalSecurity, knownSecuritySchemes) {
  if (Object.hasOwn(operation, "security")) {
    const opKeys = securityKeys(operation.security);
    if (opKeys.length === 0) {
      return "public";
    }
    return opKeys.join(", ");
  }
  const globalKeys = securityKeys(globalSecurity);
  if (globalKeys.length > 0) {
    return globalKeys.join(", ");
  }
  if (knownSecuritySchemes.size > 0) {
    return Array.from(knownSecuritySchemes).sort().join(", ");
  }
  return "public";
}

function openApiSpecPaths(rootPath) {
  const openapiDir = path.join(rootPath, "api/openapi");
  if (!fs.existsSync(openapiDir)) {
    throw new Error(`${openapiDir}: directory not found`);
  }
  const entries = fs.readdirSync(openapiDir, { withFileTypes: true });
  return entries
    .filter((entry) => entry.isFile() && (entry.name.endsWith(".yaml") || entry.name.endsWith(".yml")))
    .map((entry) => path.join(openapiDir, entry.name))
    .sort((left, right) => path.basename(left).localeCompare(path.basename(right)));
}

function catalogueEntry(rootPath, specFilePath) {
  const spec = parseYamlObject(readText(specFilePath));
  if (!spec || typeof spec !== "object") {
    throw new Error(`${specFilePath}: expected OpenAPI object`);
  }
  const relPath = path.relative(rootPath, specFilePath).replaceAll(path.sep, "/");
  const serviceId = path.basename(specFilePath).replace(/\.(yaml|yml)$/i, "");
  const title = spec?.info?.title ? String(spec.info.title) : serviceId;
  const version = spec?.info?.version ? String(spec.info.version) : "0.0.0";

  const securitySchemes = spec?.components?.securitySchemes && typeof spec.components.securitySchemes === "object"
    ? Object.keys(spec.components.securitySchemes)
    : [];
  const knownSchemes = new Set(securitySchemes.map((scheme) => String(scheme)));

  const basePath = serverBasePath(spec);
  const globalSecurity = spec.security;
  const operations = [];

  if (spec.paths && typeof spec.paths === "object") {
    for (const routePath of Object.keys(spec.paths).sort()) {
      const pathItem = spec.paths[routePath];
      if (!pathItem || typeof pathItem !== "object" || typeof routePath !== "string") {
        continue;
      }
      for (const method of HTTP_METHODS) {
        const operation = pathItem[method];
        if (!operation || typeof operation !== "object") {
          continue;
        }
        operations.push({
          method: method.toUpperCase(),
          path: normalizePath(`${basePath}${routePath}`) || "/",
          operationId: operation.operationId ? String(operation.operationId) : "-",
          summary: operation.summary ? String(operation.summary) : "-",
          security: effectiveSecurity(operation, globalSecurity, knownSchemes)
        });
      }
    }
  }
  operations.sort((a, b) => `${a.path}:${a.method}`.localeCompare(`${b.path}:${b.method}`));

  return {
    serviceId,
    contractPath: relPath,
    title,
    version,
    endpointCount: operations.length,
    securitySchemes: knownSchemes.size > 0 ? Array.from(knownSchemes).sort().join(", ") : "public",
    serverBaseUrl: firstServerUrl(spec),
    operations
  };
}

export function renderMarkdown(entries) {
  const lines = [];
  lines.push("# API Catalogue");
  lines.push("");
  lines.push("This catalogue is generated from the OpenAPI contracts under `api/openapi`.");
  lines.push("");
  lines.push("- Source of truth: `api/openapi/*.yaml`");
  lines.push("- Scope: Open Finance capability services + bounded-context services");
  lines.push("");
  lines.push("## Service Inventory");
  lines.push("");
  lines.push("| Service | Contract | Title | Version | Endpoints | Security Schemes |");
  lines.push("|---|---|---|---|---:|---|");
  for (const entry of entries) {
    lines.push(
      `| \`${entry.serviceId}\` | \`${entry.contractPath}\` | ${entry.title} | `
      + `\`${entry.version}\` | ${entry.endpointCount} | ${entry.securitySchemes} |`
    );
  }
  lines.push("");
  lines.push("## Endpoint Catalogue");
  lines.push("");

  for (const entry of entries) {
    lines.push(`## ${entry.title} (\`${entry.serviceId}\`)`);
    lines.push("");
    lines.push(`- Contract: \`${entry.contractPath}\``);
    lines.push(`- Version: \`${entry.version}\``);
    lines.push(`- Security schemes: ${entry.securitySchemes}`);
    lines.push(`- Server base URL: \`${entry.serverBaseUrl}\``);
    lines.push("");
    if (entry.operations.length === 0) {
      lines.push("No endpoints are currently declared in this contract.");
      lines.push("");
      continue;
    }
    lines.push("| Method | Path | Operation ID | Summary | Effective Security |");
    lines.push("|---|---|---|---|---|");
    for (const operation of entry.operations) {
      lines.push(
        `| \`${operation.method}\` | \`${operation.path}\` | \`${operation.operationId}\` | `
        + `${operation.summary} | ${operation.security} |`
      );
    }
    lines.push("");
  }

  lines.push("## Security Coverage Summary");
  lines.push("");
  lines.push("- Protected contracts: contracts with bearer/DPoP schemes and explicit operation security definitions.");
  lines.push("- Public contracts: contracts with no security schemes and/or public operations.");
  lines.push("- Mandatory controls for protected APIs: mTLS at gateway, OAuth2/OIDC token validation, DPoP proof validation, scope checks, rate limiting, structured audit logs.");
  lines.push("");
  lines.push("> If runtime routes differ from this catalogue, update the relevant OpenAPI file first and regenerate this document as part of the same change set.");
  lines.push("");
  return lines.join("\n");
}

export async function generateCatalog(rootPath) {
  const files = await openApiSpecPaths(rootPath);
  const entries = files.map((file) => catalogueEntry(rootPath, file));
  return renderMarkdown(entries);
}

export function checkCatalog(outputPath, generated) {
  if (!fileExists(outputPath)) {
    return [`${outputPath}: missing output file`];
  }
  const existing = readText(outputPath);
  if (existing === generated) {
    return [];
  }
  return [
    `${outputPath}: generated API catalogue is out of sync.\n`
      + "Run: node tools/validation-node/src/bin/generate-api-catalog.mjs --root . --output docs/API_CATALOGUE.md --write"
  ];
}

function parseArgs(argv) {
  const args = {
    root: ".",
    output: "docs/API_CATALOGUE.md",
    check: false,
    write: false
  };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    } else if (argv[i] === "--output" && argv[i + 1]) {
      args.output = argv[++i];
    } else if (argv[i] === "--check") {
      args.check = true;
    } else if (argv[i] === "--write") {
      args.write = true;
    }
  }
  return args;
}

export async function main(argv = process.argv) {
  const args = parseArgs(argv);
  const root = resolveRoot(args.root);
  const outputPath = path.isAbsolute(args.output) ? args.output : path.join(root, args.output);

  const generated = await generateCatalog(root);
  if (args.write) {
    writeText(outputPath, generated);
    console.log(`API catalogue written: ${outputPath}`);
  }
  if (args.check) {
    const issues = checkCatalog(outputPath, generated);
    if (issues.length > 0) {
      console.log("API catalogue validation failed:");
      issues.forEach((issue) => console.log(issue));
      return 1;
    }
    console.log("API catalogue validation passed.");
    return 0;
  }
  if (!args.write) {
    process.stdout.write(generated);
  }
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  main(process.argv).then((code) => {
    process.exitCode = code;
  });
}
