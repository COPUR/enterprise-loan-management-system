#!/usr/bin/env node

import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

import { parseYamlObject } from "../lib/yaml-utils.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
export const REPOSITORY_ROOT = path.resolve(__dirname, "../../../..");
export const DEFAULT_TOPOLOGY_PATH = path.join(
  REPOSITORY_ROOT,
  "governance/github/organization-topology.yaml",
);

const KINDS = new Set(["service", "platform", "plugin", "contracts", "library", "governance"]);
const MIGRATION_MODES = new Set(["extract", "slice", "bootstrap"]);
const PROJECT_FIELD_TYPES = new Set(["TEXT", "NUMBER", "DATE", "SINGLE_SELECT"]);
const KEBAB_CASE = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;
const JAVA_PACKAGE = /^[a-z][a-z0-9]*(?:\.[a-z][a-z0-9]*)+$/;
const LAYER_REPOSITORY = /-(?:domain|application|infrastructure)$/;

export function parseArgs(argv) {
  const args = {
    command: "validate",
    file: DEFAULT_TOPOLOGY_PATH,
    org: "",
    confirmOrg: "",
    waves: [],
  };
  const tokens = [...argv];
  if (tokens[0] && !tokens[0].startsWith("--")) {
    args.command = tokens.shift();
  }
  while (tokens.length > 0) {
    const token = tokens.shift();
    if (token === "--help") {
      args.help = true;
      continue;
    }
    const value = tokens.shift();
    if (!value) {
      throw new Error(`missing value for ${token}`);
    }
    if (token === "--file") args.file = path.resolve(value);
    else if (token === "--org") args.org = value;
    else if (token === "--confirm-org") args.confirmOrg = value;
    else if (token === "--waves") args.waves = value.split(",").map(Number);
    else throw new Error(`unknown option: ${token}`);
  }
  return args;
}

export function loadTopology(filePath = DEFAULT_TOPOLOGY_PATH) {
  return parseYamlObject(fs.readFileSync(filePath, "utf8"));
}

function duplicates(values) {
  const seen = new Set();
  return values.filter((value) => {
    if (seen.has(value)) return true;
    seen.add(value);
    return false;
  });
}

export function validateTopology(topology) {
  const errors = [];
  if (topology.schemaVersion !== 1) errors.push("schemaVersion must be 1");
  const organization = topology.organization ?? {};
  if (!KEBAB_CASE.test(organization.login ?? "")) errors.push("organization.login must be lowercase kebab-case");
  if (!JAVA_PACKAGE.test(organization.packageNamespace ?? "")) errors.push("organization.packageNamespace must be a Java package");
  if (organization.repositoryVisibility !== "private") errors.push("organization.repositoryVisibility must be private");
  if (organization.defaultBranch !== "main") errors.push("organization.defaultBranch must be main");
  if (!organization.project?.title) errors.push("organization.project.title is required");
  const projectFields = organization.project?.fields ?? [];
  for (const name of duplicates(projectFields.map((field) => field.name))) errors.push(`duplicate project field: ${name}`);
  for (const field of projectFields) {
    if (!String(field.name ?? "").trim()) errors.push("project field name is required");
    if (!PROJECT_FIELD_TYPES.has(field.type)) errors.push(`invalid project field type: ${field.type}`);
    if (field.type === "SINGLE_SELECT" && (!Array.isArray(field.options) || field.options.length < 2)) {
      errors.push(`project field ${field.name} requires at least two options`);
    }
  }

  const teams = Array.isArray(topology.teams) ? topology.teams : [];
  const repositories = Array.isArray(topology.repositories) ? topology.repositories : [];
  if (teams.length === 0) errors.push("at least one team is required");
  if (repositories.length === 0) errors.push("at least one repository is required");

  const teamSlugs = teams.map((team) => team.slug);
  for (const slug of duplicates(teamSlugs)) errors.push(`duplicate team slug: ${slug}`);
  for (const team of teams) {
    if (!KEBAB_CASE.test(team.slug ?? "")) errors.push(`invalid team slug: ${team.slug}`);
    if (!String(team.name ?? "").trim()) errors.push(`team ${team.slug} must have a name`);
  }
  const knownTeams = new Set(teamSlugs);

  const names = repositories.map((repository) => repository.name);
  const contexts = repositories.map((repository) => repository.boundedContext);
  const packageRoots = repositories.map((repository) => repository.packageRoot).filter(Boolean);
  const eventNamespaces = repositories.map((repository) => repository.eventNamespace).filter(Boolean);
  for (const name of duplicates(names)) errors.push(`duplicate repository name: ${name}`);
  for (const context of duplicates(contexts)) errors.push(`duplicate bounded context: ${context}`);
  for (const packageRoot of duplicates(packageRoots)) errors.push(`duplicate package root: ${packageRoot}`);
  for (const namespace of duplicates(eventNamespaces)) errors.push(`duplicate event namespace: ${namespace}`);

  for (const repository of repositories) {
    const label = repository.name ?? "<unnamed>";
    if (!KEBAB_CASE.test(label)) errors.push(`invalid repository name: ${label}`);
    if (repository.kind === "service" && LAYER_REPOSITORY.test(label)) {
      errors.push(`${label}: hexagonal layers must not be separate repositories`);
    }
    if (!KINDS.has(repository.kind)) errors.push(`${label}: invalid kind ${repository.kind}`);
    if (repository.kind === "service" && !label.endsWith("-service")) errors.push(`${label}: service repository must end with -service`);
    if (!knownTeams.has(repository.owningTeam)) errors.push(`${label}: unknown owning team ${repository.owningTeam}`);
    if (!Number.isInteger(repository.wave) || repository.wave < 0) errors.push(`${label}: wave must be a non-negative integer`);
    if (!String(repository.boundedContext ?? "").trim()) errors.push(`${label}: boundedContext is required`);
    if (!String(repository.description ?? "").trim()) errors.push(`${label}: description is required`);
    if (!String(repository.dataAuthority ?? "").trim()) errors.push(`${label}: dataAuthority is required`);
    if (String(repository.dataAuthority ?? "").toLowerCase().includes("shared")) errors.push(`${label}: shared data authority is forbidden`);
    if (repository.kind === "service" && repository.dataAuthority === "none") errors.push(`${label}: service must own durable authority`);
    if (repository.packageRoot && !JAVA_PACKAGE.test(repository.packageRoot)) errors.push(`${label}: invalid packageRoot ${repository.packageRoot}`);
    if (repository.packageRoot && !repository.packageRoot.startsWith(`${organization.packageNamespace}.`)) {
      errors.push(`${label}: packageRoot must be below ${organization.packageNamespace}`);
    }
    if (repository.kind === "service" && !repository.packageRoot) errors.push(`${label}: Java service requires packageRoot`);
    if (!MIGRATION_MODES.has(repository.migration?.mode)) errors.push(`${label}: invalid migration mode`);
    const sourcePaths = repository.migration?.sourcePaths;
    if (!Array.isArray(sourcePaths) || sourcePaths.length === 0) errors.push(`${label}: migration.sourcePaths is required`);
    for (const sourcePath of sourcePaths ?? []) {
      if (path.isAbsolute(sourcePath) || sourcePath.split(/[\\/]/).includes("..")) errors.push(`${label}: unsafe source path ${sourcePath}`);
      else if (!fs.existsSync(path.join(REPOSITORY_ROOT, sourcePath))) errors.push(`${label}: source path does not exist ${sourcePath}`);
    }
  }

  const openFinanceServices = repositories.filter(
    (repository) => repository.kind === "service" && repository.portfolio === "open-finance",
  );
  if (openFinanceServices.length !== 18) errors.push(`expected 18 Open Finance services, found ${openFinanceServices.length}`);
  return errors;
}

export function selectRepositories(topology, waves = []) {
  if (waves.length === 0) return topology.repositories;
  const selected = new Set(waves);
  return topology.repositories.filter((repository) => selected.has(repository.wave));
}

export function buildProvisioningPlan(topology, { org = "", waves = [] } = {}) {
  const organization = org || topology.organization.login;
  const repositories = selectRepositories(topology, waves);
  const selectedTeams = new Set(repositories.map((repository) => repository.owningTeam));
  return {
    organization,
    project: topology.organization.project,
    teams: topology.teams.filter((team) => selectedTeams.has(team.slug)),
    repositories,
  };
}

function shellQuote(value) {
  return `'${String(value).replaceAll("'", `'\\''`)}'`;
}

export function renderPlan(plan) {
  const lines = [
    `# Organization must already exist: https://github.com/${plan.organization}`,
    `gh api ${shellQuote(`orgs/${plan.organization}`)}`,
  ];
  for (const team of plan.teams) {
    lines.push(
      `gh api ${shellQuote(`orgs/${plan.organization}/teams/${team.slug}`)} >/dev/null 2>&1 || `
        + `gh api --method POST ${shellQuote(`orgs/${plan.organization}/teams`)} -f name=${shellQuote(team.name)} -f privacy=closed`,
    );
  }
  for (const repository of plan.repositories) {
    const fullName = `${plan.organization}/${repository.name}`;
    lines.push(
      `gh repo view ${shellQuote(fullName)} >/dev/null 2>&1 || `
        + `gh repo create ${shellQuote(fullName)} --private --description ${shellQuote(repository.description)} --disable-wiki`,
    );
  }
  const projectTitleJson = JSON.stringify(plan.project.title);
  lines.push(
    `PROJECT_NUMBER="$(gh project list --owner ${shellQuote(plan.organization)} --format json --jq ${shellQuote(`.projects[] | select(.title == ${projectTitleJson}) | .number`)} | head -n 1)"`,
    `[ -n "$PROJECT_NUMBER" ] || PROJECT_NUMBER="$(gh project create --owner ${shellQuote(plan.organization)} --title ${shellQuote(plan.project.title)} --format json --jq '.number')"`,
    "# The apply command also links repositories and grants team push access idempotently.",
  );
  for (const field of plan.project.fields ?? []) {
    const options = field.type === "SINGLE_SELECT"
      ? ` --single-select-options ${shellQuote(field.options.join(","))}`
      : "";
    lines.push(
      `gh project field-create \"$PROJECT_NUMBER\" --owner ${shellQuote(plan.organization)} --name ${shellQuote(field.name)} --data-type ${field.type}${options}`,
    );
  }
  return `${lines.join("\n")}\n`;
}

function runGh(args, { allowFailure = false } = {}) {
  const result = spawnSync("gh", args, { encoding: "utf8" });
  if (result.error) throw result.error;
  if (result.status !== 0 && !allowFailure) {
    throw new Error((result.stderr || result.stdout || `gh ${args.join(" ")} failed`).trim());
  }
  return result;
}

function ensureTeam(org, team) {
  const existing = runGh(["api", `orgs/${org}/teams/${team.slug}`], { allowFailure: true });
  if (existing.status === 0) return;
  runGh(["api", "--method", "POST", `orgs/${org}/teams`, "-f", `name=${team.name}`, "-f", "privacy=closed"]);
}

function ensureRepository(org, repository) {
  const fullName = `${org}/${repository.name}`;
  const existing = runGh(["repo", "view", fullName], { allowFailure: true });
  if (existing.status !== 0) {
    runGh(["repo", "create", fullName, "--private", "--description", repository.description, "--disable-wiki"]);
  }
  runGh([
    "api", "--method", "PUT", `orgs/${org}/teams/${repository.owningTeam}/repos/${fullName}`,
    "-f", "permission=push",
  ]);
}

function ensureProject(org, project) {
  const listed = runGh(["project", "list", "--owner", org, "--format", "json"]);
  const payload = JSON.parse(listed.stdout || "[]");
  const projects = Array.isArray(payload) ? payload : (payload.projects ?? []);
  let current = projects.find((candidate) => candidate.title === project.title);
  if (!current) {
    const created = runGh(["project", "create", "--owner", org, "--title", project.title, "--format", "json"]);
    current = JSON.parse(created.stdout);
  }
  const number = current.number ?? current.project?.number;
  if (!number) throw new Error(`could not determine project number for ${project.title}`);
  return number;
}

function ensureProjectFields(org, projectNumber, fields) {
  const listed = runGh(["project", "field-list", String(projectNumber), "--owner", org, "--format", "json"]);
  const payload = JSON.parse(listed.stdout || "[]");
  const currentFields = Array.isArray(payload) ? payload : (payload.fields ?? []);
  const currentNames = new Set(currentFields.map((field) => field.name));
  for (const field of fields ?? []) {
    if (currentNames.has(field.name)) continue;
    const args = [
      "project", "field-create", String(projectNumber), "--owner", org,
      "--name", field.name, "--data-type", field.type,
    ];
    if (field.type === "SINGLE_SELECT") {
      args.push("--single-select-options", field.options.join(","));
    }
    runGh(args);
  }
}

export function applyPlan(plan, { confirmOrg = "" } = {}) {
  if (confirmOrg !== plan.organization) {
    throw new Error(`refusing GitHub writes: pass --confirm-org ${plan.organization}`);
  }
  runGh(["auth", "status"]);
  const orgResult = runGh(["api", `orgs/${plan.organization}`], { allowFailure: true });
  if (orgResult.status !== 0) {
    throw new Error(
      `GitHub organization ${plan.organization} does not exist or is not accessible; an owner must create it at https://github.com/account/organizations/new`,
    );
  }
  for (const team of plan.teams) ensureTeam(plan.organization, team);
  for (const repository of plan.repositories) ensureRepository(plan.organization, repository);
  const projectNumber = ensureProject(plan.organization, plan.project);
  ensureProjectFields(plan.organization, projectNumber, plan.project.fields);
  for (const repository of plan.repositories) {
    runGh([
      "project", "link", String(projectNumber), "--owner", plan.organization,
      "--repo", repository.name,
    ]);
  }
  return { projectNumber, repositories: plan.repositories.length, teams: plan.teams.length };
}

export function usage() {
  return `Usage: node github-ddd-topology.mjs [validate|plan|apply] [options]\n\n`
    + `Options:\n`
    + `  --file PATH          Topology YAML (default: governance/github/organization-topology.yaml)\n`
    + `  --org LOGIN          Override the manifest organization login\n`
    + `  --waves 0,1,2        Limit repository provisioning to migration waves\n`
    + `  --confirm-org LOGIN  Required exact confirmation for apply\n`;
}

export function main(argv = process.argv.slice(2)) {
  const args = parseArgs(argv);
  if (args.help) {
    process.stdout.write(usage());
    return 0;
  }
  const topology = loadTopology(args.file);
  const errors = validateTopology(topology);
  if (errors.length > 0) {
    for (const error of errors) process.stderr.write(`ERROR: ${error}\n`);
    return 1;
  }
  const plan = buildProvisioningPlan(topology, { org: args.org, waves: args.waves });
  if (args.command === "validate") {
    process.stdout.write(`Topology valid: ${plan.repositories.length} repositories, ${plan.teams.length} teams, organization ${plan.organization}\n`);
    return 0;
  }
  if (args.command === "plan") {
    process.stdout.write(renderPlan(plan));
    return 0;
  }
  if (args.command === "apply") {
    const result = applyPlan(plan, { confirmOrg: args.confirmOrg });
    process.stdout.write(`Provisioned ${result.repositories} repositories and ${result.teams} teams; project ${result.projectNumber}\n`);
    return 0;
  }
  throw new Error(`unknown command: ${args.command}`);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    process.exitCode = main();
  } catch (error) {
    process.stderr.write(`ERROR: ${error.message}\n`);
    process.exitCode = 1;
  }
}
