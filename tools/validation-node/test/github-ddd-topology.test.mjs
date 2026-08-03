import fs from "node:fs";
import test from "node:test";
import assert from "node:assert/strict";

import {
  DEFAULT_TOPOLOGY_PATH,
  buildProvisioningPlan,
  loadTopology,
  parseArgs,
  renderPlan,
  selectRepositories,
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

test("argument parser requires explicit apply inputs without changing defaults", () => {
  const args = parseArgs(["apply", "--org", "regulated-finance", "--waves", "0,2", "--confirm-org", "regulated-finance"]);
  assert.equal(args.command, "apply");
  assert.equal(args.org, "regulated-finance");
  assert.deepEqual(args.waves, [0, 2]);
  assert.equal(args.confirmOrg, "regulated-finance");
  assert.equal(parseArgs([]).command, "validate");
});
