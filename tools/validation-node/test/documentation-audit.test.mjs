import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

import {
  auditDocumentation,
  extractMarkdownTargets,
  extractPlantUmlTargets,
  resolveLocalTarget,
  validateCurrentBaseline,
} from "../src/bin/documentation-audit.mjs";

test("documentation target extraction ignores fenced examples and remote includes", () => {
  assert.deepEqual(
    extractMarkdownTargets("[local](docs/a.md) ![image](images/a.svg)\n```md\n[ignored](missing.md)\n```"),
    ["docs/a.md", "images/a.svg"],
  );
  assert.deepEqual(
    extractPlantUmlTargets("!include common.puml\n!includeurl https://example.test/c4.puml\n!include <C4/C4_Context>"),
    ["common.puml"],
  );
});

test("documentation audit detects missing and escaping local targets", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "docs-audit-"));
  fs.mkdirSync(path.join(root, "docs"));
  fs.writeFileSync(path.join(root, "docs", "index.md"), "[ok](ok.md) [missing](missing.md)");
  fs.writeFileSync(path.join(root, "docs", "ok.md"), "# OK\n");
  const audit = auditDocumentation(root, ["docs/index.md", "docs/ok.md"]);
  assert.equal(audit.fileCount, 2);
  assert.deepEqual(audit.broken.map((finding) => finding.target), ["missing.md"]);
  assert.match(resolveLocalTarget(root, path.join(root, "docs/index.md"), "../../secret").error, /escapes/);
});

test("current baseline requires repository-contained existing documents", () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "docs-baseline-"));
  fs.writeFileSync(path.join(root, "README.md"), "# Current\n");
  assert.deepEqual(validateCurrentBaseline(root, { schemaVersion: 1, currentDocuments: ["README.md"] }), []);
  const errors = validateCurrentBaseline(root, {
    schemaVersion: 2,
    currentDocuments: ["missing.md", "../outside.md"],
  });
  assert.ok(errors.some((error) => error.includes("schemaVersion")));
  assert.ok(errors.some((error) => error.includes("missing")));
  assert.ok(errors.some((error) => error.includes("escapes")));

  const currencyErrors = validateCurrentBaseline(root, {
    schemaVersion: 1,
    currentDocuments: ["README.md"],
    forbiddenCurrentText: ["# Current"],
    requiredCurrentText: { "README.md": ["Java 25"] },
  });
  assert.ok(currencyErrors.some((error) => error.includes("forbidden stale text")));
  assert.ok(currencyErrors.some((error) => error.includes("required current text is missing")));
});
