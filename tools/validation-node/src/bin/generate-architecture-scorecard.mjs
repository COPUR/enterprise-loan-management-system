import fs from "node:fs";
import path from "node:path";
import { resolveRoot } from "../lib/io.mjs";

const INCLUDE_RE = /^\s*include\s+'([^']+)'\s*$/;

function readText(filePath) {
  if (!fs.existsSync(filePath)) {
    return "";
  }
  return fs.readFileSync(filePath, "utf8");
}

function parseIncludes(settingsFilePath) {
  if (!fs.existsSync(settingsFilePath)) {
    return [];
  }
  const modules = [];
  const lines = readText(settingsFilePath).split(/\r?\n/);
  for (const raw of lines) {
    const line = raw.trim();
    if (!line || line.startsWith("//")) {
      continue;
    }
    const match = line.match(INCLUDE_RE);
    if (match) {
      modules.push(match[1]);
    }
  }
  return modules;
}

function countFiles(dirPath) {
  if (!fs.existsSync(dirPath)) {
    return 0;
  }
  let count = 0;
  const stack = [dirPath];
  while (stack.length > 0) {
    const current = stack.pop();
    const entries = fs.readdirSync(current, { withFileTypes: true });
    for (const entry of entries) {
      const full = path.join(current, entry.name);
      if (entry.isDirectory()) {
        stack.push(full);
      } else if (entry.isFile()) {
        count += 1;
      }
    }
  }
  return count;
}

function serviceSlug(moduleId) {
  return moduleId.startsWith("service:openfinance-")
    ? moduleId.replace("service:openfinance-", "")
    : "";
}

function terraformExists(rootPath, moduleId) {
  const slug = serviceSlug(moduleId);
  if (!slug) {
    return false;
  }
  const candidates = [
    `infra/terraform/services/${slug}`,
    `infra/terraform/services/${slug.replace("consent-authorization-service", "consent-and-authorization-service")}`
  ];
  return candidates.some((candidate) => fs.existsSync(path.join(rootPath, candidate)));
}

function openApiForModule(rootPath, moduleId) {
  if (moduleId.includes(":") && !moduleId.startsWith("service:")) {
    const parent = moduleId.split(":")[0];
    const candidate = path.join(rootPath, "api/openapi", `${parent}.yaml`);
    return [fs.existsSync(candidate), fs.existsSync(candidate) ? path.relative(rootPath, candidate).replaceAll(path.sep, "/") : ""];
  }
  if (moduleId.startsWith("service:openfinance-")) {
    const slug = moduleId.replace("service:openfinance-", "");
    const candidate = path.join(rootPath, "api/openapi", `${slug}.yaml`);
    return [fs.existsSync(candidate), fs.existsSync(candidate) ? path.relative(rootPath, candidate).replaceAll(path.sep, "/") : ""];
  }
  if (moduleId.startsWith("stub:")) {
    const ctx = moduleId.replace("stub:", "");
    const candidate = path.join(rootPath, "api/openapi", `${ctx}.yaml`);
    return [fs.existsSync(candidate), fs.existsSync(candidate) ? path.relative(rootPath, candidate).replaceAll(path.sep, "/") : ""];
  }
  return [false, ""];
}

function classify(mainFiles, testFiles, hasBuild, hasCoverageGate) {
  if (!hasBuild && mainFiles === 0 && testFiles === 0) {
    return "stub";
  }
  if (mainFiles === 0 && testFiles === 0) {
    return "empty";
  }
  if (mainFiles > 0 && testFiles === 0) {
    return "needs-tests";
  }
  if (mainFiles > 0 && testFiles > 0 && !hasCoverageGate) {
    return "needs-gates";
  }
  if (mainFiles > 0 && testFiles > 0 && hasCoverageGate) {
    return "aligned";
  }
  return "partial";
}

function computeScore({
  hasBuild,
  mainFiles,
  testFiles,
  hasCoverageGate,
  hasArchTests,
  hasOpenApi,
  hasJenkins,
  hasGitlab,
  hasTerraform
}) {
  let score = 0;
  score += hasBuild ? 15 : 0;
  score += mainFiles > 0 ? 15 : 0;
  score += testFiles > 0 ? 15 : 0;
  score += hasCoverageGate ? 15 : 0;
  score += hasArchTests ? 10 : 0;
  score += hasOpenApi ? 10 : 0;
  score += (hasJenkins || hasGitlab) ? 10 : 0;
  score += hasTerraform ? 10 : 0;
  return score;
}

function riskSummary({
  mainFiles,
  testFiles,
  hasCoverageGate,
  hasOpenApi,
  hasJenkins,
  hasGitlab,
  hasTerraform,
  isService
}) {
  const risks = [];
  if (mainFiles > 0 && testFiles === 0) {
    risks.push("missing-tests");
  }
  if (mainFiles > 0 && !hasCoverageGate) {
    risks.push("no-coverage-gate");
  }
  if (mainFiles > 0 && !hasOpenApi) {
    risks.push("no-openapi");
  }
  if (mainFiles > 0 && !(hasJenkins || hasGitlab)) {
    risks.push("no-service-ci");
  }
  if (isService && !hasTerraform) {
    risks.push("no-terraform-stack");
  }
  return risks.join(",");
}

function moduleRecordFromPath(rootPath, moduleId, modulePath, origin, isService = false) {
  const exists = fs.existsSync(modulePath);
  const buildFile = path.join(modulePath, "build.gradle");
  const hasBuild = fs.existsSync(buildFile);
  const buildContent = readText(buildFile);
  const mainFiles = countFiles(path.join(modulePath, "src/main/java")) + countFiles(path.join(modulePath, "src/main/kotlin"));
  const testFiles = countFiles(path.join(modulePath, "src/test/java")) + countFiles(path.join(modulePath, "src/test/kotlin"));
  const hasCoverageGate = buildContent.includes("jacocoTestCoverageVerification") || buildContent.includes("validateBankingTestCoverage");
  const hasArchTests = ["archTest", "architectureTest", "propertyTest"].some((token) => buildContent.includes(token));
  const [hasOpenApi, openApiPath] = openApiForModule(rootPath, moduleId);
  const hasJenkins = fs.existsSync(path.join(modulePath, "Jenkinsfile"));
  const hasGitlab = fs.existsSync(path.join(modulePath, ".gitlab-ci.yml"));
  const hasTerraform = terraformExists(rootPath, moduleId);
  const classification = classify(mainFiles, testFiles, hasBuild, hasCoverageGate);
  const score = computeScore({
    hasBuild,
    mainFiles,
    testFiles,
    hasCoverageGate,
    hasArchTests,
    hasOpenApi,
    hasJenkins,
    hasGitlab,
    hasTerraform
  });
  const risks = riskSummary({
    mainFiles,
    testFiles,
    hasCoverageGate,
    hasOpenApi,
    hasJenkins,
    hasGitlab,
    hasTerraform,
    isService
  });
  return {
    moduleId,
    path: modulePath,
    origin,
    exists,
    hasBuild,
    mainFiles,
    testFiles,
    hasCoverageGate,
    hasArchTests,
    hasOpenApi,
    openApiPath,
    hasJenkins,
    hasGitlab,
    hasTerraform,
    classification,
    score,
    risks
  };
}

export function buildModuleRecords(rootPath) {
  const records = [];
  const activeModules = parseIncludes(path.join(rootPath, "settings.gradle"));
  for (const moduleId of [...activeModules].sort()) {
    const modulePath = path.join(rootPath, ...moduleId.split(":"));
    records.push(moduleRecordFromPath(rootPath, moduleId, modulePath, "root-settings"));
  }

  const servicesRoot = path.join(rootPath, "services");
  if (fs.existsSync(servicesRoot)) {
    const entries = fs.readdirSync(servicesRoot, { withFileTypes: true });
    for (const entry of entries.filter((e) => e.isDirectory() && e.name.startsWith("openfinance-")).sort((a, b) => a.name.localeCompare(b.name))) {
      const modulePath = path.join(servicesRoot, entry.name);
      records.push(moduleRecordFromPath(rootPath, `service:${entry.name}`, modulePath, "standalone-service", true));
    }
  }

  const stubsRoot = path.join(rootPath, "services/bounded-contexts");
  if (fs.existsSync(stubsRoot)) {
    const entries = fs.readdirSync(stubsRoot, { withFileTypes: true });
    for (const entry of entries.filter((e) => e.isDirectory()).sort((a, b) => a.name.localeCompare(b.name))) {
      const moduleId = `stub:${entry.name}`;
      const stubPath = path.join(stubsRoot, entry.name);
      const [hasOpenApi, openApiPath] = openApiForModule(rootPath, moduleId);
      const hasJenkins = fs.existsSync(path.join(stubPath, "Jenkinsfile"));
      const hasGitlab = fs.existsSync(path.join(stubPath, ".gitlab-ci.yml"));
      const score = computeScore({
        hasBuild: false,
        mainFiles: 0,
        testFiles: 0,
        hasCoverageGate: false,
        hasArchTests: false,
        hasOpenApi,
        hasJenkins,
        hasGitlab,
        hasTerraform: false
      });
      records.push({
        moduleId,
        path: stubPath,
        origin: "extraction-stub",
        exists: true,
        hasBuild: false,
        mainFiles: 0,
        testFiles: 0,
        hasCoverageGate: false,
        hasArchTests: false,
        hasOpenApi,
        openApiPath,
        hasJenkins,
        hasGitlab,
        hasTerraform: false,
        classification: "stub",
        score,
        risks: "stub-only"
      });
    }
  }
  return records;
}

export function writeCsv(records, outputFilePath, rootPath) {
  fs.mkdirSync(path.dirname(outputFilePath), { recursive: true });
  const header = [
    "module_id", "origin", "path", "exists", "has_build", "main_files", "test_files", "has_coverage_gate",
    "has_arch_tests", "has_openapi", "openapi_path", "has_jenkins", "has_gitlab", "has_terraform",
    "classification", "score", "risks"
  ];
  const lines = [header.join(",")];
  const sorted = [...records].sort((a, b) => (b.score - a.score) || a.moduleId.localeCompare(b.moduleId));
  for (const r of sorted) {
    const values = [
      r.moduleId,
      r.origin,
      path.relative(rootPath, r.path).replaceAll(path.sep, "/"),
      String(r.exists).toLowerCase(),
      String(r.hasBuild).toLowerCase(),
      String(r.mainFiles),
      String(r.testFiles),
      String(r.hasCoverageGate).toLowerCase(),
      String(r.hasArchTests).toLowerCase(),
      String(r.hasOpenApi).toLowerCase(),
      r.openApiPath,
      String(r.hasJenkins).toLowerCase(),
      String(r.hasGitlab).toLowerCase(),
      String(r.hasTerraform).toLowerCase(),
      r.classification,
      String(r.score),
      r.risks
    ];
    lines.push(values.map((v) => `"${String(v).replaceAll("\"", "\"\"")}"`).join(","));
  }
  fs.writeFileSync(outputFilePath, `${lines.join("\n")}\n`, "utf8");
}

export function writeMarkdown(records, outputFilePath, rootPath) {
  fs.mkdirSync(path.dirname(outputFilePath), { recursive: true });
  const sorted = [...records].sort((a, b) => (b.score - a.score) || a.moduleId.localeCompare(b.moduleId));
  const total = sorted.length;
  const aligned = sorted.filter((r) => r.classification === "aligned").length;
  const needsTests = sorted.filter((r) => r.classification === "needs-tests").length;
  const needsGates = sorted.filter((r) => r.classification === "needs-gates").length;
  const stubs = sorted.filter((r) => r.classification === "stub").length;
  const avgScore = total > 0 ? Number((sorted.reduce((acc, current) => acc + current.score, 0) / total).toFixed(1)) : 0;

  const lines = [];
  lines.push("# Architecture Scorecard (Wave 0 Baseline)");
  lines.push("");
  lines.push("## Summary");
  lines.push(`- Total modules assessed: ${total}`);
  lines.push(`- Aligned modules: ${aligned}`);
  lines.push(`- Modules needing tests: ${needsTests}`);
  lines.push(`- Modules needing gates: ${needsGates}`);
  lines.push(`- Stub modules: ${stubs}`);
  lines.push(`- Average score: ${avgScore}/100`);
  lines.push("");
  lines.push("## Top Risk Modules");
  const risky = sorted.filter((r) => r.risks && r.risks !== "stub-only");
  for (const r of risky.sort((a, b) => (a.score - b.score) || a.moduleId.localeCompare(b.moduleId)).slice(0, 10)) {
    lines.push(`- \`${r.moduleId}\` (${r.score}/100): ${r.risks}`);
  }
  lines.push("");
  lines.push("## Detailed Scorecard");
  lines.push("| Module | Origin | Score | Class | Main | Test | Cov Gate | Arch Tests | OpenAPI | CI | Terraform | Risks |");
  lines.push("|---|---|---:|---|---:|---:|---|---|---|---|---|---|");
  for (const r of sorted) {
    const ci = (r.hasJenkins || r.hasGitlab) ? "Y" : "N";
    lines.push(
      `| \`${r.moduleId}\` | ${r.origin} | ${r.score} | ${r.classification} | ${r.mainFiles} | ${r.testFiles} | `
      + `${r.hasCoverageGate ? "Y" : "N"} | ${r.hasArchTests ? "Y" : "N"} | ${r.hasOpenApi ? "Y" : "N"} | ${ci} | `
      + `${r.hasTerraform ? "Y" : "N"} | ${r.risks || "-"} |`
    );
  }
  lines.push("");
  lines.push("## Artifact Paths");
  lines.push(`- CSV: \`${path.relative(rootPath, outputFilePath.replace(/\.md$/i, ".csv")).replaceAll(path.sep, "/")}\``);
  lines.push(`- Markdown: \`${path.relative(rootPath, outputFilePath).replaceAll(path.sep, "/")}\``);
  lines.push("");
  fs.writeFileSync(outputFilePath, lines.join("\n"), "utf8");
}

function parseArgs(argv) {
  const args = {
    root: ".",
    outputDir: "docs/enterprisearchitecture/implementation-development/transformation/outputs",
    basename: "architecture-scorecard-latest"
  };
  for (let i = 2; i < argv.length; i += 1) {
    if (argv[i] === "--root" && argv[i + 1]) {
      args.root = argv[++i];
    } else if (argv[i] === "--output-dir" && argv[i + 1]) {
      args.outputDir = argv[++i];
    } else if (argv[i] === "--basename" && argv[i + 1]) {
      args.basename = argv[++i];
    }
  }
  return args;
}

export function main(argv = process.argv) {
  const args = parseArgs(argv);
  const rootPath = resolveRoot(args.root);
  const outputDir = path.resolve(rootPath, args.outputDir);
  const mdPath = path.join(outputDir, `${args.basename}.md`);
  const csvPath = path.join(outputDir, `${args.basename}.csv`);

  const records = buildModuleRecords(rootPath);
  writeCsv(records, csvPath, rootPath);
  writeMarkdown(records, mdPath, rootPath);

  console.log(`Wrote: ${mdPath}`);
  console.log(`Wrote: ${csvPath}`);
  console.log(`Modules assessed: ${records.length}`);
  return 0;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  process.exitCode = main(process.argv);
}
