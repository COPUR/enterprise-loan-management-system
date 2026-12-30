import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import YAML from "yaml";

import {
  formatOwnershipReport,
  loadManifest,
  main,
  normalizeDirPath,
  parseArgs,
  parseCodeownersRules,
  validateFolderOwnershipMapping,
  walkRelativeFiles,
  writeReportAtomically,
} from "../src/bin/folder-ownership-mapping-validator.mjs";

test("folder-ownership-mapping-validator helpers handle edge cases and CLI options", () => {
  const parsed = parseArgs([
    "--root",
    "/tmp/repo",
    "--manifest",
    "custom.yaml",
    "--format",
    "json",
    "--output",
    "out.json",
    "-h",
  ]);
  assert.equal(parsed.root, "/tmp/repo");
  assert.equal(parsed.manifest, "custom.yaml");
  assert.equal(parsed.format, "json");
  assert.equal(parsed.output, "out.json");
  assert.equal(parsed.help, true);

  assert.equal(normalizeDirPath(" /loan-context/ "), "loan-context");
  assert.equal(normalizeDirPath(null), "");

  const rules = parseCodeownersRules("# comment\n\ninvalidline\n/docs/ @COPUR\n/api/ nonowner\n");
  assert.deepEqual(rules.get("/docs/"), ["@COPUR"]);
  assert.equal(rules.has("/api/"), false);

  const helpLogs = [];
  assert.equal(main(["--help"], { log: (line) => helpLogs.push(line), error: () => {} }), 0);
  assert.match(helpLogs[0], /Usage: folder-ownership-mapping-validator\.mjs/);
});

test("folder-ownership-mapping-validator handles missing manifest, invalid YAML, and missing docs/dirs cleanly", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "elms10-unit-"));
  try {
    const missingResult = validateFolderOwnershipMapping({ repoRoot: tmpDir });
    assert.equal(missingResult.ok, false);
    assert.match(missingResult.violations[0], /manifest not found/);

    const badYamlPath = path.join(tmpDir, "bad.yaml");
    fs.writeFileSync(badYamlPath, "- list-item-not-object\n");
    assert.throws(() => loadManifest(badYamlPath), /Invalid folder ownership mapping YAML object/);

    const emptyManifestPath = path.join(tmpDir, "empty.yaml");
    fs.writeFileSync(
      emptyManifestPath,
      YAML.stringify({
        schemaVersion: "",
        card: "",
        story: "",
        canonicalDirectories: [
          { path: "" },
          { path: "nested/dir", category: "c", owningStream: "o", supportingOwner: "s", policy: "p" },
          { path: "missing-canonical", category: "c", owningStream: "o", supportingOwner: "s", policy: "p" },
        ],
        duplicateAndLegacyMappings: [
          { path: "" },
          { path: "../escape", classification: "c", owningStream: "o", supportingOwner: "s", disposition: "d", canonicalTarget: "x" },
          {
            path: "legacy-with-residual",
            classification: "c",
            owningStream: "o",
            supportingOwner: "s",
            disposition: "d",
            canonicalTarget: "legacy-with-residual",
            allowResidualFiles: ["legacy-with-residual/README.md"],
          },
          {
            path: "missing-legacy",
            classification: "c",
            owningStream: "o",
            supportingOwner: "s",
            disposition: "d",
            canonicalTarget: " , ",
          },
        ],
      }),
    );

    fs.mkdirSync(path.join(tmpDir, "legacy-with-residual/build"), { recursive: true });
    fs.writeFileSync(path.join(tmpDir, "legacy-with-residual/build/ignored.txt"), "ignored");
    fs.writeFileSync(path.join(tmpDir, "legacy-with-residual/unexpected.java"), "class X {}");

    const walked = walkRelativeFiles(tmpDir, "legacy-with-residual");
    assert.deepEqual(walked, ["legacy-with-residual/unexpected.java"]);
    assert.deepEqual(walkRelativeFiles(tmpDir, "does-not-exist"), []);

    const errors = [];
    const rc = main(
      ["--root", tmpDir, "--manifest", emptyManifestPath],
      { log: () => {}, error: (msg) => errors.push(msg) },
    );
    assert.equal(rc, 1);
    assert.match(errors[0], /FAIL: Folder ownership mapping validation failed/);
    assert.match(errors[0], /unexpected residual files/);

    const outFile = path.join(tmpDir, "report/out.json");
    const firstWrite = writeReportAtomically(outFile, formatOwnershipReport({
      ok: true,
      checkedTopLevelDirectories: 1,
      canonicalCount: 1,
      duplicateLegacyCount: 0,
      violations: [],
    }, "json"));
    assert.equal(firstWrite.written, true);

    const secondWrite = writeReportAtomically(outFile, fs.readFileSync(outFile, "utf8"));
    assert.equal(secondWrite.written, false);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("folder-ownership-mapping-validator main writes JSON report when format=text and --output is provided", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "elms10-main-ok-"));
  try {
    fs.mkdirSync(path.join(tmpDir, "loan-context"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, "loan-service"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, "docs/architecture"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, ".github"), { recursive: true });
    fs.mkdirSync(path.join(tmpDir, "governance"), { recursive: true });

    fs.writeFileSync(
      path.join(tmpDir, "docs/architecture/MODULE_OWNERSHIP_MAP.md"),
      "`loan-context/` `loan-service/` `docs/` `.github/` `governance/`\n",
    );
    fs.writeFileSync(
      path.join(tmpDir, ".github/CODEOWNERS"),
      "/loan-context/ @COPUR\n/loan-service/ @COPUR\n/docs/ @COPUR\n/.github/ @COPUR\n/governance/ @COPUR\n",
    );
    fs.writeFileSync(
      path.join(tmpDir, "governance/folder-ownership-mapping.yaml"),
      YAML.stringify({
        schemaVersion: "1.0.0",
        card: "ELMS-10",
        story: "ST-017",
        canonicalDirectories: [
          { path: "loan-context", category: "bc", owningStream: "Lend", supportingOwner: "Risk", policy: "active" },
          { path: "docs", category: "gov", owningStream: "Arch", supportingOwner: "All", policy: "active" },
          { path: ".github", category: "ci", owningStream: "DevSecOps", supportingOwner: "Arch", policy: "active" },
          { path: "governance", category: "gov", owningStream: "Arch", supportingOwner: "DevSecOps", policy: "active" },
        ],
        duplicateAndLegacyMappings: [
          {
            path: "loan-service",
            classification: "deprecated",
            owningStream: "Lend",
            supportingOwner: "Arch",
            canonicalTarget: "loan-context",
            disposition: "frozen",
          },
        ],
      }),
    );

    const outPath = path.join(tmpDir, "build/ownership.json");
    const logs = [];
    const rc = main(
      ["--root", tmpDir, "--output", outPath],
      { log: (msg) => logs.push(msg), error: () => {} },
    );
    assert.equal(rc, 0);
    assert.match(logs[0], /PASS: Folder ownership mapping validated/);
    const parsedOut = JSON.parse(fs.readFileSync(outPath, "utf8"));
    assert.equal(parsedOut.ok, true);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
