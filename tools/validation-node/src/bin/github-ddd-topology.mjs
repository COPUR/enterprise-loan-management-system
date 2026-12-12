#!/usr/bin/env node

import fs from "node:fs";
import path from "node:path";
import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { fileURLToPath } from "node:url";

import { parseYamlObject } from "../lib/yaml-utils.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
export const REPOSITORY_ROOT = path.resolve(__dirname, "../../../..");
export const DEFAULT_TOPOLOGY_PATH = path.join(
  REPOSITORY_ROOT,
  "governance/github/organization-topology.yaml",
);
export const DEFAULT_ADM_BACKLOG_PATH = path.join(
  REPOSITORY_ROOT,
  "governance/github/open-finance-adm-backlog.json",
);
export const DEFAULT_PROGRAM_PROJECTS_PATH = path.join(
  REPOSITORY_ROOT,
  "governance/github/program-projects.json",
);

export const PROGRAM_PROJECT_FIELDS = [
  { name: "Epic", type: "TEXT" },
  { name: "Priority", type: "SINGLE_SELECT", options: ["P0", "P1", "P2", "P3"] },
  { name: "Owning Team", type: "TEXT" },
  { name: "Estimate", type: "TEXT" },
  { name: "Dependencies", type: "TEXT" },
  { name: "Delivery Gate", type: "SINGLE_SELECT", options: ["Not Started", "Evidence Pending", "Approved"] },
  { name: "Risk", type: "SINGLE_SELECT", options: ["Regulatory", "High", "Medium", "Low"] },
  { name: "Target", type: "SINGLE_SELECT", options: ["Production", "Architecture"] },
];

const KINDS = new Set(["service", "platform", "plugin", "contracts", "library", "governance"]);
const MIGRATION_MODES = new Set(["extract", "slice", "bootstrap"]);
const PROJECT_FIELD_TYPES = new Set(["TEXT", "NUMBER", "DATE", "SINGLE_SELECT"]);
const PROJECT_LAYOUTS = new Set(["table", "board", "roadmap"]);
const PROJECT_OPTION_COLORS = new Set(["GRAY", "BLUE", "GREEN", "YELLOW", "ORANGE", "RED", "PINK", "PURPLE"]);
const KEBAB_CASE = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;
const JAVA_PACKAGE = /^[a-z][a-z0-9]*(?:\.[a-z][a-z0-9]*)+$/;
const GITHUB_LOGIN = /^[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?$/;
const LAYER_REPOSITORY = /-(?:domain|application|infrastructure)$/;

export function parseArgs(argv) {
  const args = {
    command: "validate",
    file: DEFAULT_TOPOLOGY_PATH,
    backlogFile: DEFAULT_ADM_BACKLOG_PATH,
    programFile: DEFAULT_PROGRAM_PROJECTS_PATH,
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
    else if (token === "--backlog-file") args.backlogFile = path.resolve(value);
    else if (token === "--program-file") args.programFile = path.resolve(value);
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

export function loadAdmBacklog(filePath = DEFAULT_ADM_BACKLOG_PATH) {
  return JSON.parse(fs.readFileSync(filePath, "utf8"));
}

export function loadProgramProjects(filePath = DEFAULT_PROGRAM_PROJECTS_PATH) {
  return JSON.parse(fs.readFileSync(filePath, "utf8"));
}

function resolveRepositoryFile(filePath, label) {
  if (!String(filePath ?? "").trim()) throw new Error(`${label} is required`);
  const resolved = path.resolve(REPOSITORY_ROOT, filePath);
  const relative = path.relative(REPOSITORY_ROOT, resolved);
  if (relative.startsWith("..") || path.isAbsolute(relative)) {
    throw new Error(`${label} must remain inside the repository: ${filePath}`);
  }
  return resolved;
}

export function parseCanonicalBacklog(markdown) {
  const epics = [];
  const stories = [];
  for (const line of markdown.split(/\r?\n/)) {
    const cells = line.split("|").slice(1, -1).map((cell) => cell.trim());
    if (/^EP-[0-9]{3}$/.test(cells[0] ?? "") && cells.length >= 6) {
      epics.push({
        id: cells[0], priority: cells[1], title: cells[2], description: cells[3],
        estimate: Number.parseInt(cells[4], 10), owner: cells[5],
      });
    }
    if (/^ST-[0-9]{3}$/.test(cells[0] ?? "") && cells.length >= 6) {
      stories.push({
        id: cells[0], epic: cells[1], priority: cells[2], title: cells[3],
        estimate: Number.parseInt(cells[4], 10), dependencies: cells[5],
      });
    }
  }
  return { epics, stories };
}

export function loadCanonicalBacklog(program) {
  const sourcePath = resolveRepositoryFile(program.sourceBacklog, "program projects sourceBacklog");
  return parseCanonicalBacklog(fs.readFileSync(sourcePath, "utf8"));
}

function duplicates(values) {
  const seen = new Set();
  return values.filter((value) => {
    if (seen.has(value)) return true;
    seen.add(value);
    return false;
  });
}

export function validateAdmBacklog(backlog) {
  const errors = [];
  if (backlog.schemaVersion !== 1) errors.push("ADM backlog schemaVersion must be 1");
  if (!String(backlog.cycle ?? "").trim()) errors.push("ADM backlog cycle is required");
  if (!Number.isInteger(backlog.projectNumber) || backlog.projectNumber < 1) {
    errors.push("ADM backlog projectNumber must be a positive integer");
  }
  const items = Array.isArray(backlog.items) ? backlog.items : [];
  const expectedIds = Array.from({ length: 12 }, (_, index) => `ST-${String(index + 43).padStart(3, "0")}`);
  const actualIds = items.map((item) => item.id);
  for (const id of duplicates(actualIds)) errors.push(`duplicate ADM backlog id: ${id}`);
  for (const id of actualIds) {
    if (!expectedIds.includes(id)) errors.push(`unexpected ADM backlog item: ${id}`);
  }
  for (const id of expectedIds) {
    if (!actualIds.includes(id)) errors.push(`missing ADM backlog item: ${id}`);
  }
  const allowed = {
    Status: new Set(["Backlog", "Ready"]),
    "Repository Type": new Set(["Service", "Platform", "Plugin", "Governance"]),
    "Cutover Gate": new Set(["Not Started"]),
    Risk: new Set(["High", "Regulatory"]),
    Target: new Set(["Production"]),
  };
  for (const item of items) {
    const label = item.id ?? "<missing>";
    if (!/^ST-[0-9]{3}$/.test(label)) errors.push(`invalid ADM backlog id: ${label}`);
    if (!String(item.title ?? "").trim()) errors.push(`${label}: title is required`);
    if (!String(item.outcome ?? "").trim()) errors.push(`${label}: outcome is required`);
    const fields = item.fields ?? {};
    for (const [name, options] of Object.entries(allowed)) {
      if (!options.has(fields[name])) errors.push(`${label}: invalid ${name}: ${fields[name]}`);
    }
    if (!/^Wave [0-5]$/.test(fields.Wave ?? "")) errors.push(`${label}: invalid Wave: ${fields.Wave}`);
    for (const name of ["Bounded Context", "Owning Team"]) {
      if (!String(fields[name] ?? "").trim()) errors.push(`${label}: ${name} is required`);
    }
  }
  return errors;
}

export function validateProgramProjects(program, backlog) {
  const errors = [];
  if (program.schemaVersion !== 1) errors.push("program projects schemaVersion must be 1");
  if (!String(program.organization ?? "").trim()) errors.push("program projects organization is required");
  if (!Number.isInteger(program.portfolioProjectNumber) || program.portfolioProjectNumber < 1) {
    errors.push("portfolioProjectNumber must be a positive integer");
  }
  if (!String(program.sourceBacklog ?? "").trim()) errors.push("program projects sourceBacklog is required");
  const projects = Array.isArray(program.projects) ? program.projects : [];
  const keys = projects.map((project) => project.key);
  const titles = projects.map((project) => project.title);
  for (const key of duplicates(keys)) errors.push(`duplicate program project key: ${key}`);
  for (const title of duplicates(titles)) errors.push(`duplicate program project title: ${title}`);
  const expectedEpicIds = backlog.epics.map((epic) => epic.id);
  const storyIdsInBacklog = backlog.stories.map((story) => story.id);
  for (const epic of duplicates(expectedEpicIds)) errors.push(`duplicate canonical epic: ${epic}`);
  for (const story of duplicates(storyIdsInBacklog)) errors.push(`duplicate canonical story: ${story}`);
  const assignedEpicIds = projects.flatMap((project) => project.epics ?? []);
  for (const epic of duplicates(assignedEpicIds)) errors.push(`epic assigned to multiple projects: ${epic}`);
  for (const epic of expectedEpicIds) {
    if (!assignedEpicIds.includes(epic)) errors.push(`epic missing from program projects: ${epic}`);
  }
  for (const epic of assignedEpicIds) {
    if (!expectedEpicIds.includes(epic)) errors.push(`unknown epic in program projects: ${epic}`);
  }
  for (const project of projects) {
    const label = project.key ?? "<missing>";
    if (!String(project.title ?? "").trim()) errors.push(`${label}: title is required`);
    if (!String(project.description ?? "").trim()) errors.push(`${label}: description is required`);
    if (!String(project.readme ?? "").trim()) errors.push(`${label}: readme is required`);
    if (!Array.isArray(project.epics) || project.epics.length === 0) errors.push(`${label}: epics are required`);
  }
  const storyIds = new Set(storyIdsInBacklog);
  const allowedStatuses = new Set(["Backlog", "Ready", "In Progress", "Review", "Gate", "Done"]);
  for (const [storyId, override] of Object.entries(program.statusOverrides ?? {})) {
    if (!storyIds.has(storyId)) errors.push(`status override references unknown story: ${storyId}`);
    if (!allowedStatuses.has(override.status)) errors.push(`${storyId}: invalid status override: ${override.status}`);
    if (!String(override.evidence ?? "").trim()) errors.push(`${storyId}: status override evidence is required`);
    else if (!fs.existsSync(resolveRepositoryFile(override.evidence, `${storyId} status override evidence`))) {
      errors.push(`${storyId}: status override evidence does not exist: ${override.evidence}`);
    }
  }
  const epicIds = new Set(expectedEpicIds);
  for (const story of backlog.stories) {
    if (!epicIds.has(story.epic)) errors.push(`${story.id}: unknown epic: ${story.epic}`);
    if (!new Set(["P0", "P1", "P2", "P3"]).has(story.priority)) {
      errors.push(`${story.id}: invalid priority: ${story.priority}`);
    }
    if (!Number.isInteger(story.estimate) || story.estimate < 1) errors.push(`${story.id}: invalid estimate`);
  }
  return errors;
}

export function buildProgramProjectBacklogs(program, backlog) {
  const epicById = new Map(backlog.epics.map((epic) => [epic.id, epic]));
  const projectByEpic = new Map(
    program.projects.flatMap((project) => project.epics.map((epic) => [epic, project])),
  );
  const projects = new Map(program.projects.map((project) => [project.key, { ...project, items: [] }]));
  const risks = { P0: "Regulatory", P1: "High", P2: "Medium", P3: "Low" };
  for (const story of backlog.stories) {
    const project = projectByEpic.get(story.epic);
    const epic = epicById.get(story.epic);
    const override = program.statusOverrides?.[story.id];
    projects.get(project.key).items.push({
      ...story,
      epicTitle: epic.title,
      owner: epic.owner,
      status: override?.status ?? "Backlog",
      evidence: override?.evidence ?? program.sourceBacklog,
      fields: {
        Status: override?.status ?? "Backlog",
        Epic: `${story.epic} ${epic.title}`,
        Priority: story.priority,
        "Owning Team": epic.owner,
        Estimate: `${story.estimate} SP`,
        Dependencies: story.dependencies,
        "Delivery Gate": "Not Started",
        Risk: risks[story.priority],
        Target: "Production",
      },
    });
  }
  return [...projects.values()];
}

export function validateTopology(topology) {
  const errors = [];
  if (topology.schemaVersion !== 1) errors.push("schemaVersion must be 1");
  const organization = topology.organization ?? {};
  if (!KEBAB_CASE.test(organization.login ?? "")) errors.push("organization.login must be lowercase kebab-case");
  if (!JAVA_PACKAGE.test(organization.packageNamespace ?? "")) errors.push("organization.packageNamespace must be a Java package");
  if (organization.repositoryVisibility !== "private") errors.push("organization.repositoryVisibility must be private");
  if (organization.defaultBranch !== "main") errors.push("organization.defaultBranch must be main");
  if (organization.minimumPlan !== "team") errors.push("organization.minimumPlan must be team for private repository rulesets");
  const maintainers = organization.bootstrapMaintainers ?? [];
  if (!Array.isArray(maintainers) || maintainers.length === 0) errors.push("organization.bootstrapMaintainers is required");
  for (const login of maintainers) {
    if (!GITHUB_LOGIN.test(login)) errors.push(`invalid bootstrap maintainer login: ${login}`);
  }
  const settings = organization.settings ?? {};
  if (settings.defaultRepositoryPermission !== "none") errors.push("organization default repository permission must be none");
  for (const key of [
    "membersCanCreateRepositories",
    "membersCanCreatePublicRepositories",
    "membersCanCreatePrivateRepositories",
    "membersCanCreateInternalRepositories",
    "membersCanForkPrivateRepositories",
  ]) {
    if (settings[key] !== false) errors.push(`organization.settings.${key} must be false`);
  }
  if (settings.webCommitSignoffRequired !== true) errors.push("organization web commit signoff must be required");
  const repositoryDefaults = organization.repositoryDefaults ?? {};
  if (repositoryDefaults.allowSquashMerge !== true) errors.push("repository defaults must allow squash merge");
  for (const key of ["allowMergeCommit", "allowRebaseMerge", "hasWiki", "hasProjects"]) {
    if (repositoryDefaults[key] !== false) errors.push(`organization.repositoryDefaults.${key} must be false`);
  }
  for (const key of ["deleteBranchOnMerge", "vulnerabilityAlerts", "automatedSecurityFixes"]) {
    if (repositoryDefaults[key] !== true) errors.push(`organization.repositoryDefaults.${key} must be true`);
  }
  if (!organization.project?.title) errors.push("organization.project.title is required");
  if (!String(organization.project?.description ?? "").trim()) errors.push("organization.project.description is required");
  if (!String(organization.project?.readme ?? "").trim()) errors.push("organization.project.readme is required");
  const statusOptions = organization.project?.statusOptions ?? [];
  if (statusOptions.length < 2) errors.push("organization.project.statusOptions requires at least two options");
  for (const option of statusOptions) {
    if (!String(option.name ?? "").trim()) errors.push("project status option name is required");
    if (!PROJECT_OPTION_COLORS.has(option.color)) errors.push(`invalid project status color: ${option.color}`);
    if (!String(option.description ?? "").trim()) errors.push(`project status ${option.name} requires a description`);
  }
  const projectViews = organization.project?.views ?? [];
  if (projectViews.length !== 5) errors.push(`expected 5 project views, found ${projectViews.length}`);
  for (const view of projectViews) {
    if (!String(view.name ?? "").trim()) errors.push("project view name is required");
    if (!PROJECT_LAYOUTS.has(view.layout)) errors.push(`invalid project view layout: ${view.layout}`);
    if (typeof view.filter !== "string") errors.push(`project view ${view.name} requires a filter string`);
  }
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
  if (!knownTeams.has(repositoryDefaults.governanceReviewTeam)) {
    errors.push(`unknown governance review team: ${repositoryDefaults.governanceReviewTeam}`);
  }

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
  const expectedStandardsUseCases = new Set(
    Array.from({ length: 15 }, (_, index) => `UC${String(index + 1).padStart(3, "0")}`),
  );
  const assignedStandardsUseCases = [];
  for (const repository of openFinanceServices) {
    if (!Array.isArray(repository.standardsUseCases)) {
      errors.push(`${repository.name}: standardsUseCases must be an array`);
      continue;
    }
    assignedStandardsUseCases.push(...repository.standardsUseCases);
  }
  for (const useCase of duplicates(assignedStandardsUseCases)) {
    errors.push(`duplicate standards use case: ${useCase}`);
  }
  for (const useCase of assignedStandardsUseCases) {
    if (!expectedStandardsUseCases.has(useCase)) errors.push(`unexpected standards use case: ${useCase}`);
  }
  for (const useCase of expectedStandardsUseCases) {
    if (!assignedStandardsUseCases.includes(useCase)) errors.push(`missing standards use case: ${useCase}`);
  }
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

function runGh(args, { allowFailure = false, input } = {}) {
  const result = spawnSync("gh", args, { encoding: "utf8", input });
  if (result.error) throw result.error;
  if (result.status !== 0 && !allowFailure) {
    throw new Error((result.stderr || result.stdout || `gh ${args.join(" ")} failed`).trim());
  }
  return result;
}

function runGhJson(args, options = {}) {
  const result = runGh(args, options);
  if (result.status !== 0) return null;
  return result.stdout.trim() ? JSON.parse(result.stdout) : {};
}

function hasHttpStatus(result, ...statuses) {
  const output = `${result.stderr ?? ""}\n${result.stdout ?? ""}`;
  return statuses.some((status) => output.includes(`HTTP ${status}`) || output.includes(`"status":"${status}"`));
}

function throwGhFailure(result, fallback) {
  throw new Error((result.stderr || result.stdout || fallback).trim());
}

function ensureTeam(org, team) {
  const existing = runGh(["api", `orgs/${org}/teams/${team.slug}`], { allowFailure: true });
  if (existing.status !== 0) {
    if (!hasHttpStatus(existing, 404)) throwGhFailure(existing, `could not inspect team ${team.slug}`);
    runGh(["api", "--method", "POST", `orgs/${org}/teams`, "-f", `name=${team.name}`, "-f", "privacy=closed"]);
    return;
  }
  runGh([
    "api", "--method", "PATCH", `orgs/${org}/teams/${team.slug}`,
    "-f", `name=${team.name}`, "-f", "privacy=closed",
  ]);
}

function ensureTeamMaintainer(org, team, login) {
  runGh([
    "api", "--method", "PUT", `orgs/${org}/teams/${team.slug}/memberships/${login}`,
    "-f", "role=maintainer",
  ]);
}

function ensureRepository(org, repository) {
  const fullName = `${org}/${repository.name}`;
  const existing = runGh(["api", `repos/${fullName}`], { allowFailure: true });
  if (existing.status !== 0) {
    if (!hasHttpStatus(existing, 404)) throwGhFailure(existing, `could not inspect repository ${fullName}`);
    runGh(["repo", "create", fullName, "--private", "--description", repository.description, "--disable-wiki"]);
  }
  runGh([
    "api", "--method", "PUT", `orgs/${org}/teams/${repository.owningTeam}/repos/${fullName}`,
    "-f", "permission=push",
  ]);
}

function ensureProject(org, project) {
  const listed = runGh(["project", "list", "--owner", org, "--limit", "100", "--format", "json"]);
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

function ensureProjectMetadata(org, projectNumber, project) {
  runGh([
    "project", "edit", String(projectNumber), "--owner", org,
    "--title", project.title,
    "--description", project.description,
    "--readme", project.readme,
    "--visibility", "PRIVATE",
  ]);
}

function ensureProjectFields(org, projectNumber, fields) {
  const listed = runGh(["project", "field-list", String(projectNumber), "--owner", org, "--format", "json"]);
  const payload = JSON.parse(listed.stdout || "[]");
  const currentFields = Array.isArray(payload) ? payload : (payload.fields ?? []);
  const currentByName = new Map(currentFields.map((field) => [field.name, field]));
  for (const field of fields ?? []) {
    const current = currentByName.get(field.name);
    if (current) {
      const expectedType = field.type === "SINGLE_SELECT" ? "ProjectV2SingleSelectField" : "ProjectV2Field";
      const currentOptions = (current.options ?? []).map((option) => option.name);
      const expectedOptions = field.options ?? [];
      if (current.type !== expectedType || JSON.stringify(currentOptions) !== JSON.stringify(expectedOptions)) {
        throw new Error(`GitHub Project field drift: ${field.name}`);
      }
      continue;
    }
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

function ensureOrganizationSettings(org, settings, remoteOrganization) {
  const args = [
    "api", "--method", "PATCH", `orgs/${org}`,
    "-f", `default_repository_permission=${settings.defaultRepositoryPermission}`,
    "-F", `members_can_create_repositories=${settings.membersCanCreateRepositories}`,
    "-F", `members_can_create_public_repositories=${settings.membersCanCreatePublicRepositories}`,
    "-F", `members_can_create_private_repositories=${settings.membersCanCreatePrivateRepositories}`,
    "-F", `members_can_fork_private_repositories=${settings.membersCanForkPrivateRepositories}`,
    "-F", `web_commit_signoff_required=${settings.webCommitSignoffRequired}`,
  ];
  if (remoteOrganization.plan?.name === "enterprise") {
    args.push("-F", `members_can_create_internal_repositories=${settings.membersCanCreateInternalRepositories}`);
  }
  runGh(args);
}

function ensureRepositorySettings(org, repository, defaults) {
  runGh([
    "api", "--method", "PATCH", `repos/${org}/${repository.name}`,
    "-F", `allow_squash_merge=${defaults.allowSquashMerge}`,
    "-F", `allow_merge_commit=${defaults.allowMergeCommit}`,
    "-F", `allow_rebase_merge=${defaults.allowRebaseMerge}`,
    "-F", `delete_branch_on_merge=${defaults.deleteBranchOnMerge}`,
    "-F", `has_wiki=${defaults.hasWiki}`,
    "-F", `has_projects=${defaults.hasProjects}`,
    "-f", "squash_merge_commit_title=PR_TITLE",
    "-f", "squash_merge_commit_message=PR_BODY",
  ]);
}

function yamlString(value) {
  return JSON.stringify(value == null ? null : String(value));
}

export function renderRepositoryBootstrapFiles(org, repository) {
  const packageRoot = repository.packageRoot ?? "not-applicable";
  const eventNamespace = repository.eventNamespace ?? "none";
  const sourcePaths = repository.migration.sourcePaths.map((sourcePath) => `\`${sourcePath}\``).join(", ");
  const standardsUseCases = Array.isArray(repository.standardsUseCases) ? repository.standardsUseCases : null;
  const standardsReadmeRow = standardsUseCases === null
    ? ""
    : `| UAE Open Finance v2 use cases | ${standardsUseCases.length > 0 ? standardsUseCases.join(", ") : "Supporting authority"} |\n`;
  const standardsOwnershipLine = standardsUseCases === null
    ? ""
    : `standardsUseCases: [${standardsUseCases.map(yamlString).join(", ")}]\n`;
  const runtimePosture = repository.deployable
    ? "This boundary targets independent deployment on Kubernetes and OpenShift. Runtime promotion requires immutable images, external secret injection, least-privilege service accounts, health probes, resource limits, network policy, observability, rollback evidence, and an approved cutover gate."
    : "This repository is a build-time, contract, library, infrastructure, or governance authority. It is not an independently deployed business runtime. Consumers must use released, versioned artifacts or governed configuration."
  const eventPosture = repository.eventNamespace
    ? `Durable business facts use the \`${repository.eventNamespace}\` namespace. Aggregate and outbox records commit in one local PostgreSQL transaction; Debezium publishes the outbox change to Kafka. Consumers use an inbox uniqueness constraint for at-least-once deduplication, and retries/DLTs must preserve correlation and trace headers.`
    : "This boundary does not own a domain-event namespace. Any integration artifacts it produces must remain versioned and must not become an undeclared event authority.";
  const javaPosture = repository.packageRoot
    ? "Java modules target Java 25 LTS and Spring Boot 4.2 where Spring runtime support applies. Domain code remains free of Spring and Jakarta Persistence annotations; infrastructure adapters own framework integration."
    : "The implementation toolchain is repository-specific. Contract and governance repositories remain runtime-neutral unless an ADR explicitly introduces an implementation dependency.";
  const files = {
    "README.md": `# ${repository.name}\n\n${repository.description}\n\n> **Governance status:** repository bootstrap is active; production cutover is **Not Started**. [\`COPUR/enterprise-loan-management-system\`](https://github.com/COPUR/enterprise-loan-management-system) remains source authority until extraction, reconciliation, security, rollback, and human approval gates are complete.\n\n## Responsibility\n\n| Attribute | Value |\n|---|---|\n| Bounded context | ${repository.boundedContext} |\n| Owning team | [@${org}/${repository.owningTeam}](https://github.com/orgs/${org}/teams/${repository.owningTeam}) |\n| Repository type | ${repository.kind} |\n| Portfolio | ${repository.portfolio} |\n${standardsReadmeRow}| Migration wave | ${repository.wave} |\n| Migration mode | ${repository.migration.mode} |\n| Monorepo source paths | ${sourcePaths} |\n| Java package root | \`${packageRoot}\` |\n| Event namespace | \`${eventNamespace}\` |\n| Data authority | \`${repository.dataAuthority}\` |\n| Independently deployable | ${repository.deployable} |\n\n## Architecture Contract\n\nThis repository owns one bounded context. Domain, application, and infrastructure are internal hexagonal layers and must not be split into separate repositories. The aggregate root protects local invariants, one database transaction does not cross aggregate boundaries, and no service may read or write another service's database. Cross-context collaboration uses versioned OpenAPI/AsyncAPI contracts or canonical Kafka events through an explicit anti-corruption layer.\n\n${javaPosture}\n\n## Reliability and Data\n\n${eventPosture}\n\nPostgreSQL is authoritative for transactional state. Redis is cache-aside acceleration only and never participates in the transaction path or becomes a source of truth. Consumers must tolerate duplicate Kafka delivery and treat a unique inbox conflict as a successful no-op.\n\n## Security and Audit\n\nProvider APIs apply the governed FAPI 2.0 security profile, including sender-constrained access where required. PII is minimized before Kafka publication; Kafka Connect transformations and ACL adapters fail closed on missing classification, invalid schema, or unauthorized fields. Secrets are externally injected and are never committed to repository or Kubernetes manifests. Audit records retain tenant, subject, correlation, causation, event, and trace identifiers without logging raw regulated data.\n\n## Deployment and Operations\n\n${runtimePosture}\n\nOperational readiness requires metrics, structured logs, distributed traces, replication-slot and consumer-lag alerts, DLT recovery procedures, reconciliation evidence, and tested backup/restore and disaster recovery runbooks.\n\n## Delivery Gates\n\nChanges use signed commits, reviewed pull requests, conventional commit messages, contract compatibility checks, architecture tests, security scans, and at least 85% coverage for changed production code. Passing CI is evidence, not production authorization. Organization-wide decisions are maintained in [\`${org}/governance-architecture\`](https://github.com/${org}/governance-architecture).\n`,
    "OWNERSHIP.yaml": `schemaVersion: 1\nrepository: ${yamlString(repository.name)}\nboundedContext: ${yamlString(repository.boundedContext)}\n${standardsOwnershipLine}portfolio: ${yamlString(repository.portfolio)}\nkind: ${yamlString(repository.kind)}\nowningTeam: ${yamlString(repository.owningTeam)}\nwave: ${repository.wave}\npackageRoot: ${yamlString(repository.packageRoot)}\ndataAuthority: ${yamlString(repository.dataAuthority)}\neventNamespace: ${yamlString(repository.eventNamespace)}\ndeployable: ${repository.deployable}\nmigrationMode: ${yamlString(repository.migration.mode)}\nsourceAuthority: ${yamlString("COPUR/enterprise-loan-management-system")}\ncutoverGate: ${yamlString("Not Started")}\n`,
    ".github/CODEOWNERS": `* @${org}/${repository.owningTeam}\n\n/.github/ @${org}/${repository.owningTeam} @${org}/architecture-governance\n/OWNERSHIP.yaml @${org}/${repository.owningTeam} @${org}/architecture-governance\n/docs/adr/ @${org}/${repository.owningTeam} @${org}/architecture-governance\n`,
    ".github/SECURITY.md": `# Security Policy\n\nDo not disclose vulnerabilities in public issues. Use the repository Security tab to create a private security advisory and include the affected revision, impact, reproduction steps, and suggested mitigation.\n\nSecurity findings are triaged by the owning team and Architecture Governance. Regulatory, credential, PII, payment, consent, or cryptographic findings require immediate escalation through the approved incident channel.\n`,
    ".github/pull_request_template.md": `## Change\n\nDescribe the bounded-context change and linked issue.\n\n## Evidence\n\n- [ ] Tests and architecture checks pass.\n- [ ] API and event compatibility were evaluated.\n- [ ] Security, privacy, and regulatory impacts were evaluated.\n- [ ] Database, deployment, and rollback impacts are documented.\n- [ ] OWNERSHIP.yaml and ADRs are updated when boundaries change.\n`,
    ".github/dependabot.yml": `version: 2\nupdates:\n  - package-ecosystem: github-actions\n    directory: /\n    schedule:\n      interval: weekly\n    labels: [dependencies, security]\n`,
    ".github/workflows/governance.yml": `name: Repository Governance\n\non:\n  push:\n    branches: [main]\n  pull_request:\n    branches: [main]\n\npermissions:\n  contents: read\n\njobs:\n  governance:\n    name: ci/governance\n    runs-on: ubuntu-latest\n    steps:\n      - name: Check out repository\n        uses: actions/checkout@v7\n      - name: Validate ownership baseline\n        shell: bash\n        run: |\n          set -euo pipefail\n          test -s README.md\n          test -s OWNERSHIP.yaml\n          test -s .github/CODEOWNERS\n          test -s .github/SECURITY.md\n          grep -q '^repository:' OWNERSHIP.yaml\n          grep -q '^boundedContext:' OWNERSHIP.yaml\n          grep -q '^owningTeam:' OWNERSHIP.yaml\n          grep -q '^cutoverGate: "Not Started"$' OWNERSHIP.yaml\n`,
    "docs/adr/README.md": `# Architecture Decisions\n\nRecord repository-specific decisions here. Organization-wide decisions remain authoritative in \`${org}/governance-architecture\`.\n`,
  };
  return files;
}

export function renderOrganizationProfileFiles(topology) {
  const { organization, repositories } = topology;
  const portfolios = new Map();
  for (const repository of repositories) {
    if (!portfolios.has(repository.portfolio)) portfolios.set(repository.portfolio, []);
    portfolios.get(repository.portfolio).push(repository);
  }
  const catalogue = [...portfolios.entries()]
    .sort(([left], [right]) => left.localeCompare(right))
    .map(([portfolio, entries]) => {
      const links = entries
        .sort((left, right) => left.name.localeCompare(right.name))
        .map((repository) => `- [\`${repository.name}\`](https://github.com/${organization.login}/${repository.name}) - ${repository.boundedContext}`)
        .join("\n");
      return `### ${portfolio}\n\n${links}`;
    })
    .join("\n\n");
  const profile = `# ${organization.displayName}\n\n${organization.displayName} is the governed organization for the Enterprise Loan Management and Open Finance platform. Its repositories align one bounded context or platform authority to one owning team and one independently governed lifecycle.\n\n> **Current authority:** the repositories below are governed extraction targets. [\`COPUR/enterprise-loan-management-system\`](https://github.com/COPUR/enterprise-loan-management-system) remains source authority, and every production cutover gate remains **Not Started** until evidence and human approvals are recorded.\n\n## Architecture Principles\n\n- Domain-Driven Design defines bounded contexts, aggregates, value objects, and explicit context maps.\n- Hexagonal architecture keeps domain code independent of Spring, persistence, messaging, and transport adapters.\n- PostgreSQL is the transactional source of truth; Redis is cache-aside acceleration only.\n- Aggregate state and outbox events commit atomically; Debezium and Kafka provide asynchronous integration.\n- Consumers use database inbox deduplication, bounded retries, DLT recovery, and idempotent side effects.\n- Versioned OpenAPI, AsyncAPI, and event schemas form the external contract; ACLs prevent model leakage.\n- PII handling, access control, secret injection, trace continuity, and immutable audit evidence fail closed.\n- Deployable services target Kubernetes and OpenShift with least privilege, external secrets, observability, and rollback gates.\n\n## Delivery Portfolio\n\nThe [Open Finance DDD Microservices Transformation project](https://github.com/orgs/${organization.login}/projects/1) is the portfolio authority. Execution projects separate security/compliance, platform/API governance, resilience, and event-integration delivery while retaining the canonical backlog in the source repository.\n\n## Repository Catalogue\n\n${catalogue}\n\n## Governance\n\nOrganization-wide ADRs, ownership policy, contract rules, and extraction gates are maintained in [\`${organization.login}/governance-architecture\`](https://github.com/${organization.login}/governance-architecture). Repository provisioning or a passing build does not by itself authorize production use.\n`;
  return {
    "README.md": `# Organization Profile\n\nThe member-visible organization profile is maintained in [\`profile/README.md\`](profile/README.md). Updates are generated from the governed DDD topology in [\`COPUR/enterprise-loan-management-system\`](https://github.com/COPUR/enterprise-loan-management-system).\n`,
    "profile/README.md": profile,
  };
}

function createGitObject(org, repositoryName, type, body) {
  return runGhJson(
    ["api", "--method", "POST", `repos/${org}/${repositoryName}/git/${type}`, "--input", "-"],
    { input: JSON.stringify(body) },
  );
}

export function gitBlobSha(content, algorithm = "sha1") {
  if (!new Set(["sha1", "sha256"]).has(algorithm)) throw new Error(`unsupported Git object hash: ${algorithm}`);
  const body = Buffer.from(content, "utf8");
  return createHash(algorithm).update(`blob ${body.length}\0`).update(body).digest("hex");
}

function updateRepositoryFiles(org, repositoryName, defaultBranch, files) {
  const fullName = `${org}/${repositoryName}`;
  const ref = runGhJson(["api", `repos/${fullName}/git/ref/heads/${defaultBranch}`]);
  const headSha = ref.object.sha;
  const headCommit = runGhJson(["api", `repos/${fullName}/git/commits/${headSha}`]);
  const currentTree = runGhJson(["api", `repos/${fullName}/git/trees/${headCommit.tree.sha}?recursive=1`]);
  const currentBlobs = new Map(
    currentTree.tree.filter((entry) => entry.type === "blob").map((entry) => [entry.path, entry.sha]),
  );
  const objectHash = headSha.length === 64 ? "sha256" : "sha1";
  const changedFiles = Object.entries(files).filter(
    ([filePath, content]) => currentBlobs.get(filePath) !== gitBlobSha(content, objectHash),
  );
  if (changedFiles.length === 0) return false;
  const treeEntries = [];
  for (const [filePath, content] of changedFiles) {
    const blob = createGitObject(org, repositoryName, "blobs", { content, encoding: "utf-8" });
    treeEntries.push({ path: filePath, mode: "100644", type: "blob", sha: blob.sha });
  }
  const tree = createGitObject(org, repositoryName, "trees", {
    base_tree: headCommit.tree.sha,
    tree: treeEntries,
  });
  const commit = createGitObject(org, repositoryName, "commits", {
    message: "chore: reconcile repository governance",
    tree: tree.sha,
    parents: [headSha],
  });
  runGhJson(
    ["api", "--method", "PATCH", `repos/${fullName}/git/refs/heads/${defaultBranch}`, "--input", "-"],
    { input: JSON.stringify({ sha: commit.sha, force: false }) },
  );
  return true;
}

function ensureRepositoryBootstrap(org, repository, defaultBranch) {
  const fullName = `${org}/${repository.name}`;
  const existing = runGh(["api", `repos/${fullName}/git/ref/heads/${defaultBranch}`], { allowFailure: true });
  const files = renderRepositoryBootstrapFiles(org, repository);
  if (existing.status === 0) {
    return updateRepositoryFiles(org, repository.name, defaultBranch, files) ? "updated" : "existing";
  }
  if (!hasHttpStatus(existing, 404, 409)) throwGhFailure(existing, `could not inspect ${fullName}:${defaultBranch}`);
  const initial = runGhJson(
    ["api", "--method", "PUT", `repos/${fullName}/contents/README.md`, "--input", "-"],
    {
      input: JSON.stringify({
        message: "chore: initialize repository",
        content: Buffer.from(files["README.md"], "utf8").toString("base64"),
      }),
    },
  );
  const headSha = initial.commit?.sha;
  if (!headSha) throw new Error(`${fullName}: initial commit SHA was not returned`);
  const headCommit = runGhJson(["api", `repos/${fullName}/git/commits/${headSha}`]);
  const treeEntries = [];
  for (const [filePath, content] of Object.entries(files)) {
    if (filePath === "README.md") continue;
    const blob = createGitObject(org, repository.name, "blobs", { content, encoding: "utf-8" });
    treeEntries.push({ path: filePath, mode: "100644", type: "blob", sha: blob.sha });
  }
  const tree = createGitObject(org, repository.name, "trees", {
    base_tree: headCommit.tree.sha,
    tree: treeEntries,
  });
  const commit = createGitObject(org, repository.name, "commits", {
    message: "chore: initialize repository governance",
    tree: tree.sha,
    parents: [headSha],
  });
  runGhJson(
    ["api", "--method", "PATCH", `repos/${fullName}/git/refs/heads/${defaultBranch}`, "--input", "-"],
    { input: JSON.stringify({ sha: commit.sha, force: false }) },
  );
  runGh(["api", "--method", "PATCH", `repos/${fullName}`, "-f", `default_branch=${defaultBranch}`]);
  return "created";
}

function ensureOrganizationProfile(topology) {
  const { organization } = topology;
  const repository = {
    name: ".github",
    description: `${organization.displayName} organization profile and governed repository catalogue.`,
    owningTeam: organization.repositoryDefaults.governanceReviewTeam,
  };
  ensureRepository(organization.login, repository);
  ensureRepositorySettings(organization.login, repository, organization.repositoryDefaults);
  ensureRepositorySecurity(organization.login, repository, organization.repositoryDefaults);
  const fullName = `${organization.login}/${repository.name}`;
  const existing = runGh(
    ["api", `repos/${fullName}/git/ref/heads/${organization.defaultBranch}`],
    { allowFailure: true },
  );
  const files = renderOrganizationProfileFiles(topology);
  if (existing.status === 0) {
    return updateRepositoryFiles(
      organization.login,
      repository.name,
      organization.defaultBranch,
      files,
    ) ? "updated" : "existing";
  }
  if (!hasHttpStatus(existing, 404, 409)) {
    throwGhFailure(existing, `could not inspect ${fullName}:${organization.defaultBranch}`);
  }
  const initial = runGhJson(
    ["api", "--method", "PUT", `repos/${fullName}/contents/README.md`, "--input", "-"],
    {
      input: JSON.stringify({
        message: "docs: initialize organization profile",
        content: Buffer.from(files["README.md"], "utf8").toString("base64"),
      }),
    },
  );
  const headSha = initial.commit?.sha;
  if (!headSha) throw new Error(`${fullName}: initial commit SHA was not returned`);
  runGh(["api", "--method", "PATCH", `repos/${fullName}`, "-f", `default_branch=${organization.defaultBranch}`]);
  updateRepositoryFiles(organization.login, repository.name, organization.defaultBranch, files);
  return "created";
}

function ensureRepositorySecurity(org, repository, defaults) {
  const fullName = `${org}/${repository.name}`;
  if (defaults.vulnerabilityAlerts) {
    runGh(["api", "--method", "PUT", `repos/${fullName}/vulnerability-alerts`]);
  }
  if (defaults.automatedSecurityFixes) {
    runGh(["api", "--method", "PUT", `repos/${fullName}/automated-security-fixes`]);
  }
}

function projectConfiguration(org, projectNumber) {
  const query = `query { organization(login: ${JSON.stringify(org)}) { projectV2(number: ${projectNumber}) { id views(first: 50) { nodes { id name layout filter } } fields(first: 50) { nodes { ... on ProjectV2Field { id name dataType } ... on ProjectV2SingleSelectField { id name options { id name color description } } } } items(first: 100) { nodes { id content { ... on DraftIssue { title } ... on Issue { title } ... on PullRequest { title } } } } } } }`;
  return runGhJson(["api", "graphql", "-f", `query=${query}`]).data.organization.projectV2;
}

export function repositoryProjectValues(repository) {
  const repositoryTypes = {
    service: "Service",
    platform: "Platform",
    plugin: "Plugin",
    contracts: "Contract",
    library: "Library",
    governance: "Governance",
  };
  const regulatoryKinds = new Set(["service", "plugin", "contracts", "governance"]);
  return {
    Status: repository.wave === 0 ? "Gate" : "Backlog",
    Wave: `Wave ${repository.wave}`,
    "Bounded Context": repository.boundedContext,
    "Repository Type": repositoryTypes[repository.kind],
    "Owning Team": repository.owningTeam,
    "Cutover Gate": "Not Started",
    Risk: regulatoryKinds.has(repository.kind) ? "Regulatory" : "High",
    Target: "Production",
  };
}

export function admBacklogProjectValues(item) {
  return { ...item.fields };
}

function projectFieldMutation(project, itemId, values) {
  const fields = new Map(project.fields.nodes.map((field) => [field.name, field]));
  const mutations = [];
  let index = 0;
  for (const [name, value] of Object.entries(values)) {
    const field = fields.get(name);
    if (!field) throw new Error(`GitHub Project field was not found: ${name}`);
    let fieldValue;
    if (field.options) {
      const option = field.options.find((candidate) => candidate.name === value);
      if (!option) throw new Error(`GitHub Project option was not found: ${name}=${value}`);
      fieldValue = `singleSelectOptionId:${JSON.stringify(option.id)}`;
    } else {
      fieldValue = `text:${JSON.stringify(value)}`;
    }
    mutations.push(
      `field${index}: updateProjectV2ItemFieldValue(input:{projectId:${JSON.stringify(project.id)},itemId:${JSON.stringify(itemId)},fieldId:${JSON.stringify(field.id)},value:{${fieldValue}}}) { projectV2Item { id } }`,
    );
    index += 1;
  }
  return `mutation { ${mutations.join(" ")} }`;
}

function ensurePortfolioItems(org, projectNumber, repositories) {
  let project = projectConfiguration(org, projectNumber);
  const itemsByTitle = new Map(
    project.items.nodes.filter((item) => item.content?.title).map((item) => [item.content.title, item]),
  );
  let created = 0;
  for (const repository of repositories) {
    const title = `[Repository] ${repository.name}`;
    let item = itemsByTitle.get(title);
    if (!item) {
      const body = `Bounded context: ${repository.boundedContext}\nOwning team: @${org}/${repository.owningTeam}\nMigration wave: ${repository.wave}\n\nRepository provisioning does not transfer production authority. Cutover requires the manifest-defined architecture, reconciliation, security, and rollback gates.`;
      const mutation = `mutation { addProjectV2DraftIssue(input:{projectId:${JSON.stringify(project.id)},title:${JSON.stringify(title)},body:${JSON.stringify(body)}}) { projectItem { id } } }`;
      const result = runGhJson(["api", "graphql", "-f", `query=${mutation}`]);
      item = result.data.addProjectV2DraftIssue.projectItem;
      created += 1;
    }
    runGh(["api", "graphql", "-f", `query=${projectFieldMutation(project, item.id, repositoryProjectValues(repository))}`]);
  }
  return { created, total: repositories.length };
}

function ensureAdmBacklogItems(org, projectNumber, backlog) {
  const project = projectConfiguration(org, projectNumber);
  const itemsByTitle = new Map(
    project.items.nodes.filter((item) => item.content?.title).map((item) => [item.content.title, item]),
  );
  let created = 0;
  for (const backlogItem of backlog.items) {
    const title = `[ADM Backlog] ${backlogItem.id} ${backlogItem.title}`;
    let item = itemsByTitle.get(title);
    if (!item) {
      const body = `ADM cycle: ${backlog.cycle}\nAccountable team: @${org}/${backlogItem.fields["Owning Team"]}\n\n${backlogItem.outcome}\n\nDetailed acceptance evidence: docs/enterprisearchitecture/project-management/OPEN_FINANCE_ADM_TRANSITION_BACKLOG_2026-08-03.md\n\nThis backlog item does not transfer source or production authority. Cutover remains Not Started.`;
      const mutation = `mutation { addProjectV2DraftIssue(input:{projectId:${JSON.stringify(project.id)},title:${JSON.stringify(title)},body:${JSON.stringify(body)}}) { projectItem { id } } }`;
      const result = runGhJson(["api", "graphql", "-f", `query=${mutation}`]);
      item = result.data.addProjectV2DraftIssue.projectItem;
      itemsByTitle.set(title, item);
      created += 1;
    }
    runGh(["api", "graphql", "-f", `query=${projectFieldMutation(project, item.id, admBacklogProjectValues(backlogItem))}`]);
  }
  return { created, total: backlog.items.length };
}

function ensureProgramBacklogItems(org, projectNumber, projectBacklog, sourceBacklog) {
  const project = projectConfiguration(org, projectNumber);
  const itemsByTitle = new Map(
    project.items.nodes.filter((item) => item.content?.title).map((item) => [item.content.title, item]),
  );
  let created = 0;
  for (const backlogItem of projectBacklog.items) {
    const title = `[Backlog] ${backlogItem.id} ${backlogItem.title}`;
    let item = itemsByTitle.get(title);
    if (!item) {
      const body = `Epic: ${backlogItem.epic} ${backlogItem.epicTitle}\nPriority: ${backlogItem.priority}\nEstimate: ${backlogItem.estimate} SP\nOwning team: ${backlogItem.owner}\nDependencies: ${backlogItem.dependencies}\n\nStatus evidence: ${backlogItem.evidence}\nCanonical backlog: ${sourceBacklog}\n\nStatus is derived conservatively from current repository evidence. Historical claims do not authorize closure or production use. Delivery Gate remains Not Started.`;
      const mutation = `mutation { addProjectV2DraftIssue(input:{projectId:${JSON.stringify(project.id)},title:${JSON.stringify(title)},body:${JSON.stringify(body)}}) { projectItem { id } } }`;
      const result = runGhJson(["api", "graphql", "-f", `query=${mutation}`]);
      item = result.data.addProjectV2DraftIssue.projectItem;
      itemsByTitle.set(title, item);
      created += 1;
    }
    runGh(["api", "graphql", "-f", `query=${projectFieldMutation(project, item.id, backlogItem.fields)}`]);
  }
  return { created, total: projectBacklog.items.length };
}

function ensureProjectStatus(org, projectNumber, expectedOptions) {
  const project = projectConfiguration(org, projectNumber);
  const status = project.fields.nodes.find((field) => field.name === "Status");
  if (!status) throw new Error("GitHub Project Status field was not found");
  const current = status.options.map(({ name, color, description }) => ({ name, color, description }));
  const expected = expectedOptions.map(({ name, color, description }) => ({ name, color, description }));
  if (JSON.stringify(current) === JSON.stringify(expected)) return;
  const options = expectedOptions.map((option) => (
    `{name:${JSON.stringify(option.name)},color:${option.color},description:${JSON.stringify(option.description)}}`
  )).join(",");
  const mutation = `mutation { updateProjectV2Field(input: { fieldId: ${JSON.stringify(status.id)}, singleSelectOptions: [${options}] }) { projectV2Field { ... on ProjectV2SingleSelectField { id name } } } }`;
  runGh(["api", "graphql", "-f", `query=${mutation}`]);
}

function ensureProjectViews(org, projectNumber, expectedViews) {
  const project = projectConfiguration(org, projectNumber);
  const currentByName = new Map(project.views.nodes.map((view) => [view.name, view]));
  for (const view of expectedViews) {
    const current = currentByName.get(view.name);
    if (current) {
      const expectedLayout = `${view.layout.toUpperCase()}_LAYOUT`;
      if (current.layout !== expectedLayout || (current.filter ?? "") !== view.filter) {
        throw new Error(`GitHub Project view drift requires explicit reconciliation: ${view.name}`);
      }
      continue;
    }
    runGh([
      "api", "--method", "POST", "-H", "X-GitHub-Api-Version: 2026-03-10",
      `orgs/${org}/projectsV2/${projectNumber}/views`, "--input", "-",
    ], { input: JSON.stringify(view) });
  }
}

export function applyOrganizationGovernance(topology, plan, { confirmOrg = "" } = {}) {
  const organization = topology.organization;
  if (confirmOrg !== plan.organization) {
    throw new Error(`refusing GitHub writes: pass --confirm-org ${plan.organization}`);
  }
  runGh(["auth", "status"]);
  const remoteOrganization = runGhJson(["api", `orgs/${plan.organization}`]);
  ensureOrganizationSettings(plan.organization, organization.settings, remoteOrganization);
  for (const team of topology.teams) {
    ensureTeam(plan.organization, team);
    for (const login of organization.bootstrapMaintainers) {
      ensureTeamMaintainer(plan.organization, team, login);
    }
  }
  const projectNumber = ensureProject(plan.organization, organization.project);
  ensureProjectMetadata(plan.organization, projectNumber, organization.project);
  ensureProjectFields(plan.organization, projectNumber, organization.project.fields);
  ensureProjectStatus(plan.organization, projectNumber, organization.project.statusOptions);
  ensureProjectViews(plan.organization, projectNumber, organization.project.views);
  for (const team of topology.teams) {
    runGh(["project", "link", String(projectNumber), "--owner", plan.organization, "--team", team.slug]);
  }
  const organizationProfile = ensureOrganizationProfile(topology);
  let initialized = 0;
  let updated = 0;
  for (const repository of plan.repositories) {
    ensureRepository(plan.organization, repository);
    runGh([
      "api", "--method", "PUT",
      `orgs/${plan.organization}/teams/${organization.repositoryDefaults.governanceReviewTeam}/repos/${plan.organization}/${repository.name}`,
      "-f", "permission=push",
    ]);
    ensureRepositorySettings(plan.organization, repository, organization.repositoryDefaults);
    const bootstrapResult = ensureRepositoryBootstrap(plan.organization, repository, organization.defaultBranch);
    if (bootstrapResult === "created") initialized += 1;
    if (bootstrapResult === "updated") updated += 1;
    ensureRepositorySecurity(plan.organization, repository, organization.repositoryDefaults);
  }
  const blockers = [];
  if (!planSatisfiesMinimum(remoteOrganization.plan?.name, organization.minimumPlan)) {
    blockers.push(`upgrade organization plan from ${remoteOrganization.plan?.name ?? "unknown"} to ${organization.minimumPlan}`);
  }
  if (!remoteOrganization.two_factor_requirement_enabled) {
    blockers.push("verify every member uses 2FA, then enable the organization 2FA requirement");
  }
  return {
    projectNumber,
    repositories: plan.repositories.length,
    teams: topology.teams.length,
    initialized,
    updated,
    blockers,
    organizationProfile,
  };
}

export function applyPortfolio(topology, { org = "", confirmOrg = "" } = {}) {
  const organization = org || topology.organization.login;
  if (confirmOrg !== organization) {
    throw new Error(`refusing GitHub writes: pass --confirm-org ${organization}`);
  }
  runGh(["auth", "status"]);
  runGh(["api", `orgs/${organization}`]);
  const projectNumber = ensureProject(organization, topology.organization.project);
  ensureProjectMetadata(organization, projectNumber, topology.organization.project);
  ensureProjectFields(organization, projectNumber, topology.organization.project.fields);
  ensureProjectStatus(organization, projectNumber, topology.organization.project.statusOptions);
  ensureProjectViews(organization, projectNumber, topology.organization.project.views);
  const result = ensurePortfolioItems(organization, projectNumber, topology.repositories);
  return { ...result, projectNumber };
}

export function applyAdmBacklog(topology, backlog, { org = "", confirmOrg = "" } = {}) {
  const organization = org || topology.organization.login;
  if (confirmOrg !== organization) {
    throw new Error(`refusing GitHub writes: pass --confirm-org ${organization}`);
  }
  runGh(["auth", "status"]);
  runGh(["api", `orgs/${organization}`]);
  const projectNumber = ensureProject(organization, topology.organization.project);
  if (projectNumber !== backlog.projectNumber) {
    throw new Error(`ADM backlog targets project ${backlog.projectNumber}, found ${projectNumber}`);
  }
  ensureProjectFields(organization, projectNumber, topology.organization.project.fields);
  ensureProjectStatus(organization, projectNumber, topology.organization.project.statusOptions);
  const result = ensureAdmBacklogItems(organization, projectNumber, backlog);
  return { ...result, projectNumber };
}

export function applyProgramProjects(topology, program, backlog, { org = "", confirmOrg = "" } = {}) {
  const organization = org || topology.organization.login;
  if (program.organization !== organization) {
    throw new Error(`program projects target ${program.organization}, requested ${organization}`);
  }
  if (confirmOrg !== organization) {
    throw new Error(`refusing GitHub writes: pass --confirm-org ${organization}`);
  }
  runGh(["auth", "status"]);
  runGh(["api", `orgs/${organization}`]);
  const projectBacklogs = buildProgramProjectBacklogs(program, backlog);
  const results = [];
  for (const projectBacklog of projectBacklogs) {
    const projectNumber = ensureProject(organization, projectBacklog);
    if (projectNumber === program.portfolioProjectNumber) {
      throw new Error(`${projectBacklog.title}: execution project resolved to portfolio project ${projectNumber}`);
    }
    ensureProjectMetadata(organization, projectNumber, projectBacklog);
    ensureProjectFields(organization, projectNumber, PROGRAM_PROJECT_FIELDS);
    ensureProjectStatus(organization, projectNumber, topology.organization.project.statusOptions);
    const result = ensureProgramBacklogItems(
      organization,
      projectNumber,
      projectBacklog,
      program.sourceBacklog,
    );
    results.push({ key: projectBacklog.key, title: projectBacklog.title, projectNumber, ...result });
  }
  return results;
}

export function planSatisfiesMinimum(actual, minimum) {
  const ranks = new Map([
    ["free", 0],
    ["pro", 1],
    ["team", 2],
    ["business_plus", 3],
    ["enterprise", 3],
  ]);
  return ranks.has(actual) && ranks.has(minimum) && ranks.get(actual) >= ranks.get(minimum);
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
  ensureProjectMetadata(plan.organization, projectNumber, plan.project);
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
  return `Usage: node github-ddd-topology.mjs [validate|plan|apply|govern|portfolio|adm-backlog|program-projects] [options]\n\n`
    + `Options:\n`
    + `  --file PATH          Topology YAML (default: governance/github/organization-topology.yaml)\n`
    + `  --backlog-file PATH  ADM backlog JSON (default: governance/github/open-finance-adm-backlog.json)\n`
    + `  --program-file PATH  Program projects JSON (default: governance/github/program-projects.json)\n`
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
  let admBacklog;
  if (args.command === "adm-backlog") {
    admBacklog = loadAdmBacklog(args.backlogFile);
    const backlogErrors = validateAdmBacklog(admBacklog);
    if (backlogErrors.length > 0) {
      for (const error of backlogErrors) process.stderr.write(`ERROR: ${error}\n`);
      return 1;
    }
  }
  let program;
  let canonicalBacklog;
  if (args.command === "program-projects") {
    program = loadProgramProjects(args.programFile);
    canonicalBacklog = loadCanonicalBacklog(program);
    const programErrors = validateProgramProjects(program, canonicalBacklog);
    if (programErrors.length > 0) {
      for (const error of programErrors) process.stderr.write(`ERROR: ${error}\n`);
      return 1;
    }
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
  if (args.command === "govern") {
    const result = applyOrganizationGovernance(topology, plan, { confirmOrg: args.confirmOrg });
    process.stdout.write(
      `Governed ${result.repositories} repositories and ${result.teams} teams; initialized ${result.initialized}; updated ${result.updated}; organization profile ${result.organizationProfile}; project ${result.projectNumber}\n`,
    );
    for (const blocker of result.blockers) process.stdout.write(`BLOCKED: ${blocker}\n`);
    return result.blockers.length === 0 ? 0 : 2;
  }
  if (args.command === "portfolio") {
    const result = applyPortfolio(topology, { org: args.org, confirmOrg: args.confirmOrg });
    process.stdout.write(`Assigned ${result.total} repositories to project ${result.projectNumber}; created ${result.created} portfolio items\n`);
    return 0;
  }
  if (args.command === "adm-backlog") {
    const result = applyAdmBacklog(topology, admBacklog, { org: args.org, confirmOrg: args.confirmOrg });
    process.stdout.write(`Assigned ${result.total} ADM backlog items to project ${result.projectNumber}; created ${result.created}\n`);
    return 0;
  }
  if (args.command === "program-projects") {
    const results = applyProgramProjects(
      topology,
      program,
      canonicalBacklog,
      { org: args.org, confirmOrg: args.confirmOrg },
    );
    for (const result of results) {
      process.stdout.write(`Assigned ${result.total} stories to project ${result.projectNumber} (${result.title}); created ${result.created}\n`);
    }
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
