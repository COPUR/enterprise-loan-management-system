import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import YAML from "yaml";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");

test("ELMS-122: inventory, overlap check, RULE-GATE-04 removal records, and safe cleanup verified", () => {
  const invPath = path.join(REPO_ROOT, "docs/audit/ELMS-122-INVENTORY-AND-REMOVAL-RECORDS.md");
  assert.ok(fs.existsSync(invPath), "Missing docs/audit/ELMS-122-INVENTORY-AND-REMOVAL-RECORDS.md");
  const inv = fs.readFileSync(invPath, "utf8");
  assert.ok(inv.includes("ELMS-116") && inv.includes("ELMS-118"), "Must document ELMS-116/118 overlap");
  assert.ok(inv.includes("ELMS-99"), "Must record ELMS-99 untouched");
  assert.ok(inv.includes("RULE-GATE-04"), "Must include RULE-GATE-04 removal records");

  assert.equal(
    fs.existsSync(path.join(REPO_ROOT, "readme 2.md")),
    false,
    "Duplicate root file 'readme 2.md' must be removed"
  );
});

test("ELMS-122: api-contracts/ contains valid OpenAPI 3.1, AsyncAPI 3.0, and README.md", () => {
  assert.ok(fs.existsSync(path.join(REPO_ROOT, "api-contracts/README.md")));

  const openapiPath = path.join(REPO_ROOT, "api-contracts/openapi/elms-core-lending-openapi.yaml");
  assert.ok(fs.existsSync(openapiPath), "Missing OpenAPI spec");
  const openapi = YAML.parse(fs.readFileSync(openapiPath, "utf8"));
  assert.ok(String(openapi.openapi || "").startsWith("3.1"), "OpenAPI spec must be 3.1.x");
  assert.ok(openapi.paths && Object.keys(openapi.paths).length >= 3, "OpenAPI spec must define core paths");

  const asyncapiPath = path.join(REPO_ROOT, "api-contracts/asyncapi/elms-domain-events-asyncapi.yaml");
  assert.ok(fs.existsSync(asyncapiPath), "Missing AsyncAPI spec");
  const asyncapi = YAML.parse(fs.readFileSync(asyncapiPath, "utf8"));
  assert.ok(String(asyncapi.asyncapi || "").startsWith("3.0"), "AsyncAPI spec must be 3.0.x");
  assert.ok(asyncapi.channels && Object.keys(asyncapi.channels).length >= 2, "AsyncAPI spec must define event channels");
});

test("ELMS-122: readme.md includes Enterprise Architecture Showcase section with BIAN, Mermaid, and contracts", () => {
  const readme = fs.readFileSync(path.join(REPO_ROOT, "readme.md"), "utf8");
  assert.ok(readme.includes("## Enterprise Architecture Showcase"), "Missing showcase heading");
  assert.ok(readme.includes("BIAN"), "Showcase must include BIAN mapping");
  assert.ok(readme.includes("```mermaid"), "Showcase must include Mermaid diagram");
  assert.ok(readme.includes("api-contracts/"), "Showcase must reference api-contracts/");
  assert.ok(
    fs.existsSync(path.join(REPO_ROOT, "docs/features/lend/adm/19_enterprise_elms_stub_cleanup_docs_contracts.feature"))
  );
});
