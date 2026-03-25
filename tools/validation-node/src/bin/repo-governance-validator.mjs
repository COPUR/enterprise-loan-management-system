import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { spawnSync } from "node:child_process";

export const RESTRICTED_PATTERNS = ["archive/", "temp-src/", "simple-test/"];
export const RESTRICTED_ALLOWED_FILES = ["archive/README.md", "temp-src/README.md", "simple-test/README.md"];
export const DEPRECATED_ROOT_PATTERNS = ["bankwide/", "bank-wide-services/", "loan-service/", "payment-service/"];
export const DEPRECATED_ALLOWED_FILES = ["bankwide/README.md", "bank-wide-services/README.md", "loan-service/README.md", "payment-service/README.md"];
export const SHARED_FOUNDATION_PATTERNS = ["shared-kernel/", "shared-infrastructure/"];
export const ADR_PATTERNS = ["docs/architecture/adr/", "docs/architecture/decisions/"];
export const REQUIRED_DOCS = [
  "docs/architecture/REPOSITORY_STRUCTURE_POLICY.md",
  "docs/architecture/MODULE_OWNERSHIP_MAP.md",
  "docs/GENERAL_BACKLOG.md"
];
export const DEPRECATED_SETTINGS_INCLUDES = [
  "include 'bankwide",
  "include 'bank-wide-services",
  "include 'loan-service",
  "include 'payment-service"
];
export const LEGACY_USE_CASE_PATTERN = /(?:UC|Uc|uc)\d{2,3}/;
export const HTTP_METHOD_PATTERN = /^\s{4}(get|post|put|patch|delete|head|options|trace):\s*$/;
export const PATH_PATTERN = /^\s{2}(\/[^:]+):\s*$/;
export const REQUEST_BODY_GENERIC_MAP_PATTERN = /(?:java\.util\.)?Map\s*<\s*String\s*,\s*Object\s*>/;
export const NON_EMPTY_OPENAPI_SPECS = [
  "api/openapi/customer-context.yaml",
  "api/openapi/loan-context.yaml",
  "api/openapi/payment-context.yaml",
  "api/openapi/risk-context.yaml",
  "api/openapi/compliance-context.yaml"
];
export const STRICT_MTLS_MESH_CONFIG = "security/service-architecture/service-mesh-config.yaml";
export const SCANNABLE_SOURCE_SUFFIXES = [
  ".java", ".kt", ".groovy", ".kts", ".yml", ".yaml", ".properties", ".xml", ".json",
  ".md", ".txt", ".adoc", ".sql", ".js", ".ts", ".tsx", ".jsx", ".py", ".sh"
];

export function flagFromEnv(env, key) {
  return String(env[key] ?? "").trim().toLowerCase() === "true";
}

export function findMissingRequiredDocs(existingPaths) {
  const existing = new Set(existingPaths);
  return REQUIRED_DOCS.filter((doc) => !existing.has(doc));
}

export function matchesAnyPrefix(filePath, patterns) {
  return patterns.some((pattern) => filePath.startsWith(pattern));
}

export function isAllowedOrDeleted(filePath, allowedFiles, deletedFiles) {
  return allowedFiles.includes(filePath) || deletedFiles.has(filePath);
}

export function collectBlockedChanges(changedFiles, patterns, allowedFiles, deletedFiles) {
  return changedFiles.filter((filePath) => (
    matchesAnyPrefix(filePath, patterns) && !isAllowedOrDeleted(filePath, allowedFiles, deletedFiles)
  ));
}

export function collectSharedHits(changedFiles) {
  return changedFiles.filter((filePath) => matchesAnyPrefix(filePath, SHARED_FOUNDATION_PATTERNS));
}

export function collectAdrHits(changedFiles) {
  return changedFiles.filter((filePath) => matchesAnyPrefix(filePath, ADR_PATTERNS));
}

export function hasDeprecatedIncludes(settingsContent) {
  const compact = settingsContent.replace(/\s+/g, " ");
  return DEPRECATED_SETTINGS_INCLUDES.some((token) => compact.includes(token));
}

export function findResidualTrackedFiles(trackedFiles, deletedFiles) {
  const residual = [];
  for (const filePath of trackedFiles) {
    if (!matchesAnyPrefix(filePath, DEPRECATED_ROOT_PATTERNS)) {
      continue;
    }
    if (filePath.endsWith("/README.md")) {
      continue;
    }
    if (deletedFiles.has(filePath)) {
      continue;
    }
    residual.push(filePath);
  }
  return residual;
}

export function isScannableSourceFile(filePath) {
  const normalized = filePath.replaceAll("\\", "/");
  if (!(`/${normalized}`).includes("/src/")) {
    return false;
  }
  if (normalized.startsWith(".git/") || normalized.startsWith(".gradle/")) {
    return false;
  }
  const wrapped = `/${normalized}`;
  if (wrapped.includes("/build/") || wrapped.includes("/target/") || wrapped.includes("/out/")) {
    return false;
  }
  const lowered = normalized.toLowerCase();
  return SCANNABLE_SOURCE_SUFFIXES.some((suffix) => lowered.endsWith(suffix));
}

export function scanSourceFilesForLegacyUseCaseNumbering(rootPath, trackedFiles) {
  const hits = [];
  const sorted = Array.from(new Set(trackedFiles)).sort();
  for (const relPath of sorted) {
    if (!isScannableSourceFile(relPath)) {
      continue;
    }
    const filePath = path.join(rootPath, relPath);
    if (!fs.existsSync(filePath) || !fs.statSync(filePath).isFile()) {
      continue;
    }
    let content = "";
    try {
      content = fs.readFileSync(filePath, "utf8");
    } catch {
      continue;
    }
    const lines = content.split(/\r?\n/);
    lines.forEach((line, index) => {
      const match = line.match(LEGACY_USE_CASE_PATTERN);
      if (match) {
        hits.push(`${relPath}:${index + 1}: ${match[0]}`);
      }
    });
  }
  return hits;
}

export function scanControllersForGenericRequestBodyMap(rootPath, trackedFiles) {
  const hits = [];
  const sorted = Array.from(new Set(trackedFiles)).sort();
  for (const relPath of sorted) {
    const normalized = relPath.replaceAll("\\", "/");
    if (!normalized.endsWith(".java")) {
      continue;
    }
    if (matchesAnyPrefix(normalized, RESTRICTED_PATTERNS) || matchesAnyPrefix(normalized, DEPRECATED_ROOT_PATTERNS)) {
      continue;
    }
    if (!normalized.toLowerCase().includes("controller")) {
      continue;
    }
    const filePath = path.join(rootPath, relPath);
    if (!fs.existsSync(filePath) || !fs.statSync(filePath).isFile()) {
      continue;
    }
    let lines = [];
    try {
      lines = fs.readFileSync(filePath, "utf8").split(/\r?\n/);
    } catch {
      continue;
    }
    for (let index = 0; index < lines.length; index += 1) {
      if (!lines[index].includes("@RequestBody")) {
        continue;
      }
      const window = lines.slice(index, index + 4).join("\n");
      if (REQUEST_BODY_GENERIC_MAP_PATTERN.test(window)) {
        hits.push(`${relPath}:${index + 1}`);
      }
    }
  }
  return hits;
}

export function extractOperationBlocks(lines) {
  const operations = [];
  let currentPath = "";
  let index = 0;
  while (index < lines.length) {
    const line = lines[index];
    const pathMatch = line.match(PATH_PATTERN);
    if (pathMatch) {
      currentPath = pathMatch[1];
      index += 1;
      continue;
    }
    const methodMatch = line.match(HTTP_METHOD_PATTERN);
    if (methodMatch && currentPath) {
      const method = methodMatch[1];
      const start = index + 1;
      let end = start;
      while (end < lines.length) {
        if (PATH_PATTERN.test(lines[end]) || HTTP_METHOD_PATTERN.test(lines[end])) {
          break;
        }
        end += 1;
      }
      operations.push([currentPath, method, lines.slice(start, end).join("\n")]);
      index = end;
      continue;
    }
    index += 1;
  }
  return operations;
}

export function operationRequiresDpop(block) {
  if (!/^\s{6}security:\s*$/m.test(block)) {
    return false;
  }
  if (/\$ref:\s*['"]#\/components\/parameters\/DPoP['"]/.test(block)) {
    return true;
  }
  return (
    block.includes("name: DPoP")
    && block.includes("in: header")
    && /^\s*required:\s*true\s*$/m.test(block)
  );
}

export function specHasRequiredDpopParameter(lines) {
  let start = -1;
  for (let idx = 0; idx < lines.length; idx += 1) {
    if (/^\s{4}DPoP:\s*$/.test(lines[idx])) {
      start = idx + 1;
      break;
    }
  }
  if (start < 0) {
    return false;
  }
  const blockLines = [];
  for (let idx = start; idx < lines.length; idx += 1) {
    if (/^\s{4}[A-Za-z0-9_\-]+:\s*$/.test(lines[idx])) {
      break;
    }
    blockLines.push(lines[idx]);
  }
  const block = blockLines.join("\n");
  return (
    /^\s{6}name:\s*DPoP\s*$/m.test(block)
    && /^\s{6}in:\s*header\s*$/m.test(block)
    && /^\s{6}required:\s*true\s*$/m.test(block)
  );
}

export function collectOpenApiDpopIssues(rootPath, trackedFiles) {
  const specs = Array.from(new Set(trackedFiles))
    .filter((filePath) => filePath.startsWith("api/openapi/") && (filePath.endsWith(".yaml") || filePath.endsWith(".yml")))
    .sort();
  const issues = [];
  for (const spec of specs) {
    const filePath = path.join(rootPath, spec);
    if (!fs.existsSync(filePath) || !fs.statSync(filePath).isFile()) {
      continue;
    }
    let lines = [];
    try {
      lines = fs.readFileSync(filePath, "utf8").split(/\r?\n/);
    } catch {
      continue;
    }
    const protectedOps = [];
    for (const [apiPath, method, block] of extractOperationBlocks(lines)) {
      if (!/^\s{6}security:\s*$/m.test(block)) {
        continue;
      }
      protectedOps.push([apiPath, method]);
      if (!operationRequiresDpop(block)) {
        issues.push(`${spec}:${apiPath} ${String(method).toUpperCase()} missing required DPoP header parameter`);
      }
    }
    if (protectedOps.length > 0 && !specHasRequiredDpopParameter(lines)) {
      issues.push(`${spec}: components.parameters.DPoP missing or not required=true header`);
    }
  }
  return issues;
}

export function collectOpenApiStructureIssues(rootPath, trackedFiles) {
  const tracked = new Set(trackedFiles);
  const issues = [];
  for (const spec of NON_EMPTY_OPENAPI_SPECS) {
    if (!tracked.has(spec)) {
      issues.push(`${spec}: required OpenAPI spec is not tracked`);
      continue;
    }
    const filePath = path.join(rootPath, spec);
    if (!fs.existsSync(filePath) || !fs.statSync(filePath).isFile()) {
      issues.push(`${spec}: required OpenAPI spec file is missing`);
      continue;
    }
    let content = "";
    try {
      content = fs.readFileSync(filePath, "utf8");
    } catch {
      issues.push(`${spec}: unable to read OpenAPI spec`);
      continue;
    }
    const lines = content.split(/\r?\n/);
    if (/^paths:\s*\{\}\s*$/m.test(content)) {
      issues.push(`${spec}: paths are empty (paths: {})`);
      continue;
    }
    if (!lines.some((line) => PATH_PATTERN.test(line))) {
      issues.push(`${spec}: no concrete API paths found under paths`);
    }
  }
  return issues;
}

export function splitYamlDocuments(content) {
  const docs = [];
  let current = [];
  for (const line of content.split(/\r?\n/)) {
    if (line.trim() === "---") {
      if (current.length > 0) {
        docs.push(current.join("\n"));
      }
      current = [];
      continue;
    }
    current.push(line);
  }
  if (current.length > 0) {
    docs.push(current.join("\n"));
  }
  return docs;
}

export function collectStrictMtlsIssues(rootPath) {
  const issues = [];
  const meshPath = path.join(rootPath, STRICT_MTLS_MESH_CONFIG);
  if (!fs.existsSync(meshPath) || !fs.statSync(meshPath).isFile()) {
    return [`${STRICT_MTLS_MESH_CONFIG}: strict mTLS baseline file is missing`];
  }
  let content = "";
  try {
    content = fs.readFileSync(meshPath, "utf8");
  } catch {
    return [`${STRICT_MTLS_MESH_CONFIG}: unable to read strict mTLS baseline file`];
  }

  const docs = splitYamlDocuments(content);
  const peerAuthDocs = docs.filter((doc) => /^\s*kind:\s*PeerAuthentication\s*$/m.test(doc));
  const destinationRuleDocs = docs.filter((doc) => /^\s*kind:\s*DestinationRule\s*$/m.test(doc));

  if (peerAuthDocs.length === 0) {
    issues.push(`${STRICT_MTLS_MESH_CONFIG}: no PeerAuthentication resource found`);
  } else {
    if (!peerAuthDocs.some((doc) => /^\s*mode:\s*STRICT\s*$/m.test(doc))) {
      issues.push(`${STRICT_MTLS_MESH_CONFIG}: PeerAuthentication exists but mtls.mode=STRICT is missing`);
    }
    const permissiveCount = peerAuthDocs.filter((doc) => /^\s*mode:\s*PERMISSIVE\s*$/m.test(doc)).length;
    if (permissiveCount > 0) {
      issues.push(`${STRICT_MTLS_MESH_CONFIG}: found ${permissiveCount} PeerAuthentication resource(s) with mtls.mode=PERMISSIVE`);
    }
  }

  if (destinationRuleDocs.length === 0) {
    issues.push(`${STRICT_MTLS_MESH_CONFIG}: no DestinationRule resources found`);
    return issues;
  }

  const internalRules = [];
  const internalWithoutIstioMutual = [];
  for (const doc of destinationRuleDocs) {
    const hostMatch = doc.match(/^\s*host:\s*([^\s#]+)\s*$/m);
    if (!hostMatch) {
      continue;
    }
    const host = hostMatch[1].trim().replace(/^['"]|['"]$/g, "");
    if (!host.endsWith(".svc.cluster.local")) {
      continue;
    }
    internalRules.push(host);
    if (!/^\s*mode:\s*ISTIO_MUTUAL\s*$/m.test(doc)) {
      const nameMatch = doc.match(/^\s*name:\s*([^\s#]+)\s*$/m);
      const name = nameMatch ? nameMatch[1].trim() : "unknown-destination-rule";
      internalWithoutIstioMutual.push(`${name} (${host})`);
    }
  }

  if (internalRules.length === 0) {
    issues.push(`${STRICT_MTLS_MESH_CONFIG}: no internal DestinationRule host (*.svc.cluster.local) found`);
  } else if (internalWithoutIstioMutual.length > 0) {
    issues.push(`${STRICT_MTLS_MESH_CONFIG}: internal DestinationRule resources missing tls.mode=ISTIO_MUTUAL: ${internalWithoutIstioMutual.join(", ")}`);
  }
  return issues;
}

export function evaluateContext(ctx) {
  const result = { errors: [], warnings: [] };
  const deleted = new Set(ctx.deletedFiles);

  const restrictedHits = collectBlockedChanges(ctx.changedFiles, RESTRICTED_PATTERNS, RESTRICTED_ALLOWED_FILES, deleted);
  if (restrictedHits.length > 0 && !ctx.allowLegacyPathEdits) {
    result.errors.push(
      "ERROR: Changes detected in frozen legacy paths.\n"
      + `${restrictedHits.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Set ALLOW_LEGACY_PATH_EDITS=true only for approved migration work."
    );
  }

  const deprecatedHits = collectBlockedChanges(ctx.changedFiles, DEPRECATED_ROOT_PATTERNS, DEPRECATED_ALLOWED_FILES, deleted);
  if (deprecatedHits.length > 0 && !ctx.allowDeprecatedRootChanges) {
    result.errors.push(
      "ERROR: Changes detected in deprecated roots.\n"
      + `${deprecatedHits.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Move changes to canonical modules or set ALLOW_DEPRECATED_ROOT_CHANGES=true for approved migration work."
    );
  }

  if (hasDeprecatedIncludes(ctx.settingsContent)) {
    result.errors.push(
      "ERROR: Deprecated roots are referenced in settings.gradle includes.\n"
      + "Use canonical modules under *-context/ and services/ instead."
    );
  }

  const residual = findResidualTrackedFiles(ctx.trackedFiles, deleted);
  if (residual.length > 0) {
    result.warnings.push(`WARN: Residual tracked files exist in deprecated roots:\n${residual.join("\n")}`);
    if (ctx.strictDeprecatedRoots) {
      result.errors.push("ERROR: STRICT_DEPRECATED_ROOTS=true and residual files were detected.");
    }
  }

  const sharedHits = collectSharedHits(ctx.changedFiles);
  const adrHits = collectAdrHits(ctx.changedFiles);
  if (sharedHits.length > 0 && adrHits.length === 0 && !ctx.allowSharedFoundationChange) {
    result.errors.push(
      "ERROR: Shared foundation changed without ADR/decision update.\n"
      + `${sharedHits.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Expected at least one accompanying change in docs/architecture/adr/ or docs/architecture/decisions/.\n"
      + "Set ALLOW_SHARED_FOUNDATION_CHANGE=true only for pre-approved emergency work."
    );
  }

  if (ctx.legacyUseCaseHits.length > 0) {
    result.errors.push(
      "ERROR: Source files contain legacy use-case numbering (UCxx/ucxx).\n"
      + `${ctx.legacyUseCaseHits.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Use capability-based names in code/config/test identifiers."
    );
  }

  if (ctx.genericRequestBodyMapHits.length > 0) {
    result.errors.push(
      "ERROR: Controllers contain generic @RequestBody Map<String,Object> payloads.\n"
      + `${ctx.genericRequestBodyMapHits.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Use strongly typed request DTOs with validation annotations."
    );
  }

  if (ctx.openapiDpopIssues.length > 0) {
    result.errors.push(
      "ERROR: OpenAPI protected operations are missing mandatory DPoP header requirements.\n"
      + `${ctx.openapiDpopIssues.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Ensure protected operations define security and required DPoP header parity."
    );
  }

  if (ctx.openapiStructureIssues.length > 0) {
    result.errors.push(
      "ERROR: OpenAPI structure validation failed for required bounded-context specs.\n"
      + `${ctx.openapiStructureIssues.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Provide concrete paths and keep required context contracts tracked in repository."
    );
  }

  if (ctx.strictMtlsIssues.length > 0) {
    result.errors.push(
      "ERROR: Strict mTLS baseline validation failed.\n"
      + `${ctx.strictMtlsIssues.map((hit) => ` - ${hit}`).join("\n")}\n`
      + "Enforce PeerAuthentication mtls.mode=STRICT and ISTIO_MUTUAL for all internal DestinationRule hosts."
    );
  }

  return result;
}

export function runCommand(args, cwdPath) {
  return spawnSync(args[0], args.slice(1), {
    cwd: cwdPath,
    encoding: "utf8"
  });
}

export function commandLines(args, cwdPath) {
  const completed = runCommand(args, cwdPath);
  if (completed.status !== 0) {
    return [];
  }
  return String(completed.stdout ?? "")
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean);
}

export function detectDiffMode(cwdPath, env) {
  const override = String(env.GOVERNANCE_DIFF_MODE ?? "").trim().toLowerCase();
  if (override === "staged") {
    return ["staged", "", ""];
  }
  if (override === "working-tree") {
    return ["working-tree", "", ""];
  }

  const baseSha = String(env.GITHUB_BASE_SHA ?? "");
  const headSha = String(env.GITHUB_SHA ?? "");
  if (baseSha && headSha) {
    return ["commit-range", baseSha, headSha];
  }

  if (!env.CI) {
    return ["working-tree", "", ""];
  }
  const hasPrev = runCommand(["git", "rev-parse", "--verify", "HEAD~1"], cwdPath).status === 0;
  if (hasPrev) {
    return ["commit-range", "HEAD~1", "HEAD"];
  }
  const emptyTree = runCommand(["git", "hash-object", "-t", "tree", "/dev/null"], cwdPath);
  const baseRef = emptyTree.status === 0 ? String(emptyTree.stdout ?? "").trim() : "";
  return ["commit-range", baseRef, "HEAD"];
}

export function collectChangedAndDeleted(cwdPath, mode, base, head) {
  let changed = [];
  let nameStatus = [];
  if (mode === "staged") {
    changed = commandLines(["git", "diff", "--cached", "--name-only"], cwdPath);
    nameStatus = commandLines(["git", "diff", "--cached", "--name-status"], cwdPath);
  } else if (mode === "working-tree") {
    changed = commandLines(["git", "diff", "--name-only", "HEAD"], cwdPath);
    nameStatus = commandLines(["git", "diff", "--name-status", "HEAD"], cwdPath);
  } else {
    changed = commandLines(["git", "diff", "--name-only", base, head], cwdPath);
    nameStatus = commandLines(["git", "diff", "--name-status", base, head], cwdPath);
  }
  const deleted = [];
  for (const line of nameStatus) {
    const parts = line.split(/\s+/, 2);
    if (parts.length === 2 && parts[0] === "D") {
      deleted.push(parts[1]);
    }
  }
  return [changed, deleted];
}

export function defaultContext() {
  return {
    changedFiles: [],
    deletedFiles: [],
    trackedFiles: [],
    settingsContent: "",
    allowLegacyPathEdits: false,
    allowDeprecatedRootChanges: false,
    allowSharedFoundationChange: false,
    strictDeprecatedRoots: false,
    legacyUseCaseHits: [],
    genericRequestBodyMapHits: [],
    openapiDpopIssues: [],
    openapiStructureIssues: [],
    strictMtlsIssues: []
  };
}

export function cli(env = process.env, output = console, options = {}) {
  const __filename = fileURLToPath(import.meta.url);
  const defaultRoot = path.resolve(path.dirname(__filename), "../../../../");
  const overrideRoot = options.rootPath || env.GOVERNANCE_ROOT;
  const root = overrideRoot ? path.resolve(String(overrideRoot)) : defaultRoot;
  process.chdir(root);

  output.log("==> Running repository governance checks");

  const [mode, baseRef, headRef] = detectDiffMode(root, env);
  if (mode === "staged") {
    output.log("Diff mode: staged index");
  } else if (mode === "working-tree") {
    output.log("Diff mode: working-tree (HEAD vs local changes)");
  } else {
    output.log(`Diff range: ${baseRef}..${headRef}`);
  }

  const [changedFiles, deletedFiles] = collectChangedAndDeleted(root, mode, baseRef, headRef);
  if (changedFiles.length === 0) {
    output.log("No changed files detected. Governance checks passed.");
    return 0;
  }

  const existingDocs = REQUIRED_DOCS.filter((docPath) => fs.existsSync(path.join(root, docPath)));
  const missingDocs = findMissingRequiredDocs(existingDocs);
  if (missingDocs.length > 0) {
    missingDocs.forEach((docPath) => output.log(`ERROR: Required governance document missing: ${docPath}`));
    return 1;
  }

  const settingsPath = path.join(root, "settings.gradle");
  const settingsContent = fs.existsSync(settingsPath) ? fs.readFileSync(settingsPath, "utf8") : "";
  const deprecatedTrackedFiles = commandLines(["git", "ls-files", "bankwide", "bank-wide-services", "loan-service", "payment-service"], root);
  const allTrackedFiles = commandLines(["git", "ls-files"], root);

  const ctx = defaultContext();
  ctx.changedFiles = changedFiles;
  ctx.deletedFiles = deletedFiles;
  ctx.trackedFiles = deprecatedTrackedFiles;
  ctx.settingsContent = settingsContent;
  ctx.allowLegacyPathEdits = flagFromEnv(env, "ALLOW_LEGACY_PATH_EDITS");
  ctx.allowDeprecatedRootChanges = flagFromEnv(env, "ALLOW_DEPRECATED_ROOT_CHANGES");
  ctx.allowSharedFoundationChange = flagFromEnv(env, "ALLOW_SHARED_FOUNDATION_CHANGE");
  ctx.strictDeprecatedRoots = flagFromEnv(env, "STRICT_DEPRECATED_ROOTS");
  ctx.legacyUseCaseHits = scanSourceFilesForLegacyUseCaseNumbering(root, allTrackedFiles);
  ctx.genericRequestBodyMapHits = scanControllersForGenericRequestBodyMap(root, allTrackedFiles);
  ctx.openapiDpopIssues = collectOpenApiDpopIssues(root, allTrackedFiles);
  ctx.openapiStructureIssues = collectOpenApiStructureIssues(root, allTrackedFiles);
  ctx.strictMtlsIssues = collectStrictMtlsIssues(root);

  const result = evaluateContext(ctx);
  result.warnings.forEach((warning) => output.log(warning));
  result.errors.forEach((error) => output.log(error));
  if (result.errors.length === 0) {
    output.log("Repository governance checks passed.");
  }
  return result.errors.length > 0 ? 1 : 0;
}

export function main(argv = process.argv) {
  // Keep CLI signature parity; currently no argv flags required.
  void argv;
  return cli(process.env, console);
}

/* c8 ignore next 3 */
if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
