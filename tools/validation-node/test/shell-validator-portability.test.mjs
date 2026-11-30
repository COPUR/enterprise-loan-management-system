import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";
import test from "node:test";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");
const portablePath = "/usr/bin:/bin";

for (const script of [
  "tools/validation/validate-st039-drill-pack.sh",
  "tools/validation/validate-cell-a-policy-pack.sh",
]) {
  test(`${script} does not require ripgrep`, () => {
    const ripgrep = spawnSync("rg", ["--version"], {
      env: { ...process.env, PATH: portablePath },
      encoding: "utf8",
    });
    assert.notEqual(ripgrep.status, 0, "test PATH unexpectedly contains ripgrep");

    const result = spawnSync("/bin/bash", [script], {
      cwd: repoRoot,
      env: { ...process.env, PATH: portablePath },
      encoding: "utf8",
    });

    assert.equal(
      result.status,
      0,
      `validator failed without ripgrep:\n${result.stdout}${result.stderr}`,
    );
  });
}

test("Open Finance service gate uses the repository Gradle wrapper", () => {
  const script = readFileSync(
    path.join(repoRoot, "scripts/verify-open-finance-services.sh"),
    "utf8",
  );

  assert.match(script, /GRADLEW?="\$REPOSITORY_ROOT\/gradlew"/);
  assert.match(script, /"\$GRADLEW?" -p "\$REPOSITORY_ROOT"/);
  assert.doesNotMatch(script, /(^|\n)gradle\s/m);
  assert.doesNotMatch(script, /for command in gradle\b/);
});
