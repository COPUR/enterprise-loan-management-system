import fs from "node:fs";
import test from "node:test";
import assert from "node:assert/strict";

import {
  DEFAULT_ADM_BACKLOG_PATH,
  DEFAULT_PROGRAM_PROJECTS_PATH,
  DEFAULT_TOPOLOGY_PATH,
  PROGRAM_PROJECT_FIELDS,
  admBacklogProjectValues,
  buildProgramProjectBacklogs,
  buildProvisioningPlan,
  gitBlobSha,
  loadAdmBacklog,
  loadCanonicalBacklog,
  loadProgramProjects,
  loadTopology,
  parseArgs,
  planSatisfiesMinimum,
  renderOrganizationProfileFiles,
  renderRepositoryBootstrapFiles,
  renderPlan,
  repositoryProjectValues,
  selectRepositories,
  validateAdmBacklog,
  validateProgramProjects,
  validateTopology,
} from "../src/bin/github-ddd-topology.mjs";

test("canonical topology defines valid DDD repository and deployment boundaries", () => {
  assert.equal(fs.existsSync(DEFAULT_TOPOLOGY_PATH), true);
  const topology = loadTopology();
  assert.deepEqual(validateTopology(topology), []);
  assert.equal(topology.repositories.length, 34);
  assert.equal(
    topology.repositories.filter((repository) => repository.kind === "service" && repository.portfolio === "open-finance").length,
    18,
  );
  assert.equal(new Set(topology.repositories.map((repository) => repository.boundedContext)).size, 34);
  assert.equal(topology.organization.project.fields.length, 7);
  assert.equal(topology.organization.project.statusOptions.length, 6);
  assert.equal(topology.organization.project.views.length, 5);
  assert.equal(topology.organization.minimumPlan, "team");
  assert.equal(topology.organization.settings.defaultRepositoryPermission, "none");
  assert.equal(topology.organization.repositoryDefaults.governanceReviewTeam, "architecture-governance");
  assert.match(topology.organization.project.readme, /Cutover Gate/);
});

test("canonical topology assigns every UAE Open Finance v2 use case exactly once", () => {
  const topology = loadTopology();
  const openFinanceServices = topology.repositories.filter(
    (repository) => repository.kind === "service" && repository.portfolio === "open-finance",
  );
  const actualUseCases = openFinanceServices.flatMap((repository) => repository.standardsUseCases).sort();
  const expectedUseCases = Array.from(
    { length: 15 },
    (_, index) => `UC${String(index + 1).padStart(3, "0")}`,
  );

  assert.deepEqual(actualUseCases, expectedUseCases);

  const invalidTopology = structuredClone(topology);
  const personalData = invalidTopology.repositories.find(
    (repository) => repository.name === "openfinance-personal-financial-data-service",
  );
  personalData.standardsUseCases = ["UC002", "UC999"];
  const errors = validateTopology(invalidTopology);

  assert.ok(errors.some((error) => error.includes("duplicate standards use case: UC002")));
  assert.ok(errors.some((error) => error.includes("unexpected standards use case: UC999")));
  assert.ok(errors.some((error) => error.includes("missing standards use case: UC001")));

  const canonicalPersonalData = topology.repositories.find(
    (repository) => repository.name === "openfinance-personal-financial-data-service",
  );
  const ownershipFiles = renderRepositoryBootstrapFiles(topology.organization.login, canonicalPersonalData);
  assert.match(ownershipFiles["README.md"], /UAE Open Finance v2 use cases \| UC001/);
  assert.match(ownershipFiles["OWNERSHIP.yaml"], /standardsUseCases: \["UC001"\]/);
});

test("canonical ADM backlog covers ST-043 through ST-054 with governed project values", () => {
  const backlog = loadAdmBacklog();
  assert.equal(DEFAULT_ADM_BACKLOG_PATH.endsWith("governance/github/open-finance-adm-backlog.json"), true);
  assert.deepEqual(validateAdmBacklog(backlog), []);
  assert.deepEqual(
    backlog.items.map((item) => item.id),
    Array.from({ length: 12 }, (_, index) => `ST-${String(index + 43).padStart(3, "0")}`),
  );
  assert.deepEqual(admBacklogProjectValues(backlog.items[0]), backlog.items[0].fields);

  const invalid = structuredClone(backlog);
  invalid.items[1].id = "ST-043";
  invalid.items[2].fields.Status = "Unknown";
  const errors = validateAdmBacklog(invalid);
  assert.ok(errors.some((error) => error.includes("duplicate ADM backlog id: ST-043")));
  assert.ok(errors.some((error) => error.includes("missing ADM backlog item: ST-044")));
  assert.ok(errors.some((error) => error.includes("invalid Status: Unknown")));
});

test("program portfolio assigns all canonical epics and stories exactly once", () => {
  const program = loadProgramProjects();
  const backlog = loadCanonicalBacklog(program);
  assert.equal(DEFAULT_PROGRAM_PROJECTS_PATH.endsWith("governance/github/program-projects.json"), true);
  assert.deepEqual(validateProgramProjects(program, backlog), []);
  assert.equal(backlog.epics.length, 15);
  assert.equal(backlog.stories.length, 54);
  assert.equal(PROGRAM_PROJECT_FIELDS.length, 8);

  const projectBacklogs = buildProgramProjectBacklogs(program, backlog);
  assert.deepEqual(projectBacklogs.map((project) => project.items.length), [14, 16, 12, 12]);
  assert.deepEqual(
    projectBacklogs.flatMap((project) => project.items.map((item) => item.id)).sort(),
    Array.from({ length: 54 }, (_, index) => `ST-${String(index + 1).padStart(3, "0")}`),
  );
  const stories = new Map(projectBacklogs.flatMap((project) => project.items.map((item) => [item.id, item])));
  assert.equal(stories.get("ST-001").status, "Backlog");
  assert.equal(stories.get("ST-039").status, "In Progress");
  assert.equal(stories.get("ST-043").status, "Ready");
  assert.equal(stories.get("ST-039").fields["Delivery Gate"], "Not Started");
});

test("program portfolio validation rejects duplicate epic ownership and unknown status evidence", () => {
  const program = structuredClone(loadProgramProjects());
  const backlog = loadCanonicalBacklog(program);
  program.projects[1].epics.push("EP-001");
  program.statusOverrides["ST-999"] = { status: "Done", evidence: "missing.md" };
  program.statusOverrides["ST-039"].evidence = "";
  const errors = validateProgramProjects(program, backlog);
  assert.ok(errors.some((error) => error.includes("epic assigned to multiple projects: EP-001")));
  assert.ok(errors.some((error) => error.includes("status override references unknown story: ST-999")));
  assert.ok(errors.some((error) => error.includes("ST-039: status override evidence is required")));
  assert.throws(
    () => loadCanonicalBacklog({ sourceBacklog: "../outside.md" }),
    /must remain inside the repository/,
  );
});

test("validation rejects permissive organization and repository governance", () => {
  const topology = structuredClone(loadTopology());
  topology.organization.settings.defaultRepositoryPermission = "read";
  topology.organization.settings.membersCanCreateRepositories = true;
  topology.organization.repositoryDefaults.allowMergeCommit = true;
  topology.organization.repositoryDefaults.governanceReviewTeam = "missing-governance-team";
  topology.organization.project.views = [];
  const errors = validateTopology(topology);
  assert.ok(errors.some((error) => error.includes("default repository permission must be none")));
  assert.ok(errors.some((error) => error.includes("membersCanCreateRepositories must be false")));
  assert.ok(errors.some((error) => error.includes("allowMergeCommit must be false")));
  assert.ok(errors.some((error) => error.includes("unknown governance review team")));
  assert.ok(errors.some((error) => error.includes("expected 5 project views")));
});

test("validation rejects layer repositories, shared databases, and namespace drift", () => {
  const topology = structuredClone(loadTopology());
  topology.repositories[0].name = "consent-domain";
  topology.repositories[0].dataAuthority = "shared-postgresql";
  topology.repositories[0].packageRoot = "com.somewhere.consent";
  const errors = validateTopology(topology);
  assert.ok(errors.some((error) => error.includes("layers must not be separate repositories")));
  assert.ok(errors.some((error) => error.includes("shared data authority is forbidden")));
  assert.ok(errors.some((error) => error.includes("packageRoot must be below com.fintechbankx")));
});

test("validation rejects duplicate ownership identities and unsafe source paths", () => {
  const topology = structuredClone(loadTopology());
  topology.repositories[1].boundedContext = topology.repositories[0].boundedContext;
  topology.repositories[1].eventNamespace = topology.repositories[0].eventNamespace;
  topology.repositories[1].migration.sourcePaths = ["../outside"];
  const errors = validateTopology(topology);
  assert.ok(errors.some((error) => error.includes("duplicate bounded context")));
  assert.ok(errors.some((error) => error.includes("duplicate event namespace")));
  assert.ok(errors.some((error) => error.includes("unsafe source path")));
});

test("validation rejects extraction inputs that do not exist", () => {
  const topology = structuredClone(loadTopology());
  topology.repositories[0].migration.sourcePaths = ["missing/bounded-context"];
  assert.ok(validateTopology(topology).some((error) => error.includes("source path does not exist")));
});

test("wave selection and provisioning plan preserve team ownership", () => {
  const topology = loadTopology();
  const waveOne = selectRepositories(topology, [1]);
  assert.equal(waveOne.length, 4);
  const plan = buildProvisioningPlan(topology, { org: "example-finance", waves: [1] });
  assert.equal(plan.organization, "example-finance");
  assert.equal(plan.repositories.length, 4);
  assert.deepEqual(
    new Set(plan.repositories.map((repository) => repository.owningTeam)),
    new Set(plan.teams.map((team) => team.slug)),
  );
});

test("dry plan uses private idempotent repository creation and a portfolio project", () => {
  const plan = buildProvisioningPlan(loadTopology(), { waves: [0] });
  const output = renderPlan(plan);
  assert.match(output, /gh repo view/);
  assert.match(output, /gh repo create/);
  assert.match(output, /--private/);
  assert.match(output, /gh project create/);
  assert.match(output, /gh project field-create/);
  assert.match(output, /Cutover Gate/);
  assert.match(output, /Open Finance DDD Microservices Transformation/);
  assert.doesNotMatch(output, /--public/);
});

test("repository bootstrap renders ownership and fail-closed governance metadata", () => {
  const topology = loadTopology();
  const repository = topology.repositories.find((candidate) => candidate.name === "platform-api-gateway");
  const files = renderRepositoryBootstrapFiles(topology.organization.login, repository);
  assert.match(files["README.md"], /API Edge/);
  assert.match(files["README.md"], /production cutover is \*\*Not Started\*\*/);
  assert.match(files["README.md"], /Java 25 LTS and Spring Boot 4\.2/);
  assert.match(files["README.md"], /Redis is cache-aside acceleration only/);
  assert.match(files["README.md"], /Kubernetes and OpenShift/);
  assert.match(files["OWNERSHIP.yaml"], /owningTeam: "platform-runtime"/);
  assert.match(files[".github/CODEOWNERS"], /@fintechbankx\/platform-runtime/);
  assert.match(files[".github/workflows/governance.yml"], /actions\/checkout@v7/);
  assert.match(files[".github/workflows/governance.yml"], /cutoverGate: "Not Started"/);
  assert.equal(Object.keys(files).length, 8);
});

test("organization profile renders the governed catalogue and authority warning", () => {
  const files = renderOrganizationProfileFiles(loadTopology());
  assert.equal(Object.keys(files).length, 2);
  assert.match(files["profile/README.md"], /FintechBankX/);
  assert.match(files["profile/README.md"], /openfinance-payment-initiation-service/);
  assert.match(files["profile/README.md"], /governance-architecture/);
  assert.match(files["profile/README.md"], /cutover gate remains \*\*Not Started\*\*/);
});

test("managed-file reconciliation uses canonical Git blob identities", () => {
  assert.equal(gitBlobSha("test\n"), "9daeafb9864cf43055ae93beb0afd6c7d144bfa4");
  assert.equal(gitBlobSha("test\n", "sha256"), "999f24152159e51756a944d32257bf22080ff8608fff87ca9a4a823764e13dbe");
  assert.throws(() => gitBlobSha("test\n", "md5"), /unsupported Git object hash/);
});

test("organization plan capability ordering accepts Team and Enterprise", () => {
  assert.equal(planSatisfiesMinimum("free", "team"), false);
  assert.equal(planSatisfiesMinimum("team", "team"), true);
  assert.equal(planSatisfiesMinimum("business_plus", "team"), true);
  assert.equal(planSatisfiesMinimum("unknown", "team"), false);
});

test("portfolio assignments encode wave, ownership, risk, and target state", () => {
  const topology = loadTopology();
  const platform = repositoryProjectValues(
    topology.repositories.find((repository) => repository.name === "platform-api-gateway"),
  );
  assert.deepEqual(platform, {
    Status: "Gate",
    Wave: "Wave 0",
    "Bounded Context": "API Edge",
    "Repository Type": "Platform",
    "Owning Team": "platform-runtime",
    "Cutover Gate": "Not Started",
    Risk: "High",
    Target: "Production",
  });
  const service = repositoryProjectValues(
    topology.repositories.find((repository) => repository.name === "openfinance-payment-execution-service"),
  );
  assert.equal(service.Status, "Backlog");
  assert.equal(service["Repository Type"], "Service");
  assert.equal(service.Risk, "Regulatory");
});

test("argument parser requires explicit apply inputs without changing defaults", () => {
  const args = parseArgs(["apply", "--org", "regulated-finance", "--waves", "0,2", "--confirm-org", "regulated-finance"]);
  assert.equal(args.command, "apply");
  assert.equal(args.org, "regulated-finance");
  assert.deepEqual(args.waves, [0, 2]);
  assert.equal(args.confirmOrg, "regulated-finance");
  const programArgs = parseArgs([
    "program-projects", "--program-file", "governance/github/program-projects.json",
  ]);
  assert.equal(programArgs.command, "program-projects");
  assert.equal(programArgs.programFile.endsWith("governance/github/program-projects.json"), true);
  assert.equal(parseArgs([]).command, "validate");
  assert.equal(parseArgs(["govern", "--waves", "0", "--confirm-org", "fintechbankx"]).command, "govern");
  assert.equal(parseArgs(["portfolio", "--confirm-org", "fintechbankx"]).command, "portfolio");
});
