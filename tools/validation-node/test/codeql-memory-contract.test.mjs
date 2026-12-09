import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import cp from "node:child_process";

const spawnSync = cp.spawnSync;
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";


const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");

// Ali approved raising the copur-free-elms runner container from 3 GiB to 6 GiB (9 Dec 2026).
// CodeQL heap must stay within ~60% of the container limit: 3584..4096 MB.
const MIN_RAM_MB = 3584;
const MAX_RAM_MB = 4096;

test("CodeQL init and analyze both set a ram budget sized for the 6 GiB ELMS runner", () => {
  // Line-based scan of each step block (the repo's yaml helper cannot load under plain Node).
  const lines = readFileSync(path.join(repoRoot, ".github/workflows/codeql.yml"), "utf8").split("\n");
  const codeqlSteps = [];
  for (let i = 0; i < lines.length; i += 1) {
    const m = lines[i].match(/^(\s*)-\s+name:/);
    if (!m) continue;
    const indent = m[1].length;
    let j = i + 1;
    const block = [lines[i]];
    while (j < lines.length && !(lines[j].match(/^(\s*)-\s+name:/) && lines[j].match(/^(\s*)-\s+name:/)[1].length <= indent) && !/^\S/.test(lines[j])) {
      block.push(lines[j]);
      j += 1;
    }
    const text = block.join("\n");
    const uses = text.match(/uses:\s*(github\/codeql-action\/(?:init|analyze)@\S+)/);
    if (uses) {
      const ram = text.match(/^\s+ram:\s*(\S.*?)\s*$/m);
      codeqlSteps.push({ uses: uses[1], with: { ram: ram ? ram[1] : undefined }, block: text });
    }
  }
  assert.equal(codeqlSteps.length, 2, "expected one CodeQL init step and one CodeQL analyze step");
  for (const step of codeqlSteps) {
    assert.equal(
      step.with?.ram,
      "${{ env.CODEQL_RAM_MB }}",
      `${step.uses} must take 'ram' from env.CODEQL_RAM_MB (set by scripts/security/shift-left-init.sh), got ${JSON.stringify(step.with?.ram)}`,
    );
  }
});

test("the single init script defines CODEQL_RAM_MB within 3584..4096 and rejects out-of-range values", () => {
  const init = readFileSync(path.join(repoRoot, "scripts/security/shift-left-init.sh"), "utf8");
  const m = init.match(/CODEQL_RAM_MB:=(\d+)/);
  assert.ok(m, "shift-left-init.sh must define CODEQL_RAM_MB with a default");
  const ram = Number(m[1]);
  assert.ok(ram >= MIN_RAM_MB && ram <= MAX_RAM_MB, `CODEQL_RAM_MB default ${ram} must be within ${MIN_RAM_MB}..${MAX_RAM_MB}`);
  for (const [value, expectOk] of [["4096", true], ["3584", true], ["2048", false], ["6144", false], ["abc", false]]) {
    const r = spawnSync("bash", ["-c", ". scripts/security/shift-left-init.sh && echo $CODEQL_RAM_MB"], {
      cwd: repoRoot,
      env: { ...process.env, CODEQL_RAM_MB: value },
      encoding: "utf8",
    });
    assert.equal(r.status === 0, expectOk, `CODEQL_RAM_MB=${value} expected ${expectOk ? "accepted" : "rejected"}, rc=${r.status}`);
  }
});

test("codeql.yml loads the single init script before the CodeQL init step", () => {
  const wf = readFileSync(path.join(repoRoot, ".github/workflows/codeql.yml"), "utf8");
  const load = wf.indexOf(". scripts/security/shift-left-init.sh");
  const init = wf.indexOf("github/codeql-action/init@");
  assert.ok(load > 0 && load < init, "workflow must source shift-left-init.sh before CodeQL init");
  assert.match(wf, /echo "CODEQL_RAM_MB=\$CODEQL_RAM_MB" >> "\$GITHUB_ENV"/);
});
