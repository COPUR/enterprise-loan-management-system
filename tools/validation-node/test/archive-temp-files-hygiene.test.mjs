import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");

const DISALLOWED_TEMP_LOCKFILES = new Set([
  "uv.lock",
  "poetry.lock",
  "Pipfile.lock",
  "package-lock.json",
  "pnpm-lock.yaml",
  "yarn.lock",
]);

function walkFiles(dir) {
  if (!fs.existsSync(dir)) {
    return [];
  }
  const results = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...walkFiles(full));
    } else if (entry.isFile()) {
      results.push(path.relative(REPO_ROOT, full));
    }
  }
  return results;
}

test("archive/temp-files must not retain abandoned vulnerable dependency lockfiles", () => {
  const tempFilesDir = path.join(REPO_ROOT, "archive", "temp-files");
  const found = walkFiles(tempFilesDir).filter((relPath) =>
    DISALLOWED_TEMP_LOCKFILES.has(path.basename(relPath))
  );
  assert.deepEqual(
    found,
    [],
    `Abandoned lockfile(s) remain under archive/temp-files: ${found.join(", ")}`
  );
});
