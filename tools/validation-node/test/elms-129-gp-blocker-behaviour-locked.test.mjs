import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");

test("ELMS-137 [RULE-DB-02]: OpenFinanceLoanController.calculateAverageRate returns BigDecimal, not double", () => {
  const src = fs.readFileSync(
    path.join(REPO_ROOT, "open-finance-context/open-finance-infrastructure/src/main/java/com/enterprise/openfinance/infrastructure/adapter/input/rest/OpenFinanceLoanController.java"),
    "utf8"
  );
  assert.ok(!/private\s+double\s+calculateAverageRate\b/.test(src), "calculateAverageRate must not return double");
  assert.ok(/private\s+(?:java\.math\.)?BigDecimal\s+calculateAverageRate\b/.test(src), "calculateAverageRate must return BigDecimal");
});

test("ELMS-137 [RULE-DB-13]: spring.jpa.open-in-view=false for payment, customer, risk, compliance, and loan contexts", () => {
  const ymls = [
    "loan-context/loan-journeys/src/main/resources/application.yml",
    "payment-context/payment-infrastructure/src/main/resources/application.yml",
    "customer-context/customer-infrastructure/src/main/resources/application.yml",
    "risk-context/risk-infrastructure/src/main/resources/application.yml",
    "compliance-context/compliance-infrastructure/src/main/resources/application.yml",
  ];
  for (const rel of ymls) {
    const p = path.join(REPO_ROOT, rel);
    assert.ok(fs.existsSync(p), `Missing ${rel}`);
    const content = fs.readFileSync(p, "utf8");
    assert.ok(/open-in-view:\s*false/.test(content), `${rel} must set open-in-view: false`);
  }
});

test("ELMS-137 [RULE-DB-02]: HsaIslamicFinanceReport.zakatCalculated is BigDecimal, not Double", () => {
  const src = fs.readFileSync(
    path.join(REPO_ROOT, "amanahfi-platform/src/main/java/com/amanahfi/platform/regulatory/infrastructure/dto/hsa/HsaIslamicFinanceReport.java"),
    "utf8"
  );
  assert.ok(!/Double\s+zakatCalculated\b/.test(src), "zakatCalculated must not be Double");
  assert.ok(/BigDecimal\s+zakatCalculated\b/.test(src), "zakatCalculated must be BigDecimal");
});

test("ELMS-137 [GP-12]: amanahfi-platform/Dockerfile builder uses digest-pinned JDK and production uses digest-pinned JRE + non-root USER", () => {
  const df = fs.readFileSync(path.join(REPO_ROOT, "amanahfi-platform/Dockerfile"), "utf8");
  const fromLines = df.split(/\r?\n/).filter((l) => /^\s*FROM\s+/i.test(l));
  assert.ok(fromLines.length >= 2, "amanahfi-platform/Dockerfile must have builder and production stages");
  const builderLine = fromLines[0];
  const prodLine = fromLines[fromLines.length - 1];
  assert.ok(builderLine.includes("@sha256:") && /jdk/i.test(builderLine) && !/jre/i.test(builderLine), `Builder stage must use digest-pinned JDK: ${builderLine}`);
  assert.ok(prodLine.includes("@sha256:") && /jre/i.test(prodLine), `Production stage must use digest-pinned JRE: ${prodLine}`);
  const userLines = df.split(/\r?\n/).filter((l) => /^\s*USER\s+/i.test(l));
  assert.ok(userLines.length > 0 && !/^USER\s+(root|0)\b/i.test(userLines[userLines.length - 1].trim()), "Production stage must set non-root USER");
});
