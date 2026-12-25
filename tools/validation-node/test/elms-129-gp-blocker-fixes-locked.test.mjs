import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "../../..");

test("ELMS-129 [BLOCKER][RULE-DB-02]: HsaApiAdapter.extractZakatAmount uses BigDecimal (no Double)", () => {
  const src = fs.readFileSync(
    path.join(REPO_ROOT, "amanahfi-platform/src/main/java/com/amanahfi/platform/regulatory/infrastructure/adapter/HsaApiAdapter.java"),
    "utf8"
  );
  assert.ok(!/private\s+Double\s+extractZakatAmount/.test(src), "extractZakatAmount must not return Double");
  assert.ok(/private\s+BigDecimal\s+extractZakatAmount/.test(src), "extractZakatAmount must return BigDecimal");
});

test("ELMS-129 [CRITICAL][RULE-DB-02]: OpenFinanceLoanController uses BigDecimal + RoundingMode (no double monetary math)", () => {
  const src = fs.readFileSync(
    path.join(REPO_ROOT, "open-finance-context/open-finance-infrastructure/src/main/java/com/enterprise/openfinance/infrastructure/adapter/input/rest/OpenFinanceLoanController.java"),
    "utf8"
  );
  assert.ok(src.includes("RoundingMode"), "OpenFinanceLoanController must use explicit RoundingMode");
  assert.ok(!/double\s+\w*(rate|amount|payment|total|interest|principal)\w*\s*=/i.test(src), "OpenFinanceLoanController must not use double for monetary math");
});

test("ELMS-129 [CRITICAL][RULE-DB-13]: spring.jpa.open-in-view: false in bounded-context application.yml", () => {
  const yml = fs.readFileSync(
    path.join(REPO_ROOT, "loan-context/loan-journeys/src/main/resources/application.yml"),
    "utf8"
  );
  assert.ok(/open-in-view:\s*false/.test(yml), "loan-context/loan-journeys application.yml must set open-in-view: false");
});

test("ELMS-129 [CRITICAL][GP-12]: target Dockerfiles use @sha256: digest pinning and non-root USER", () => {
  const dockerfiles = [
    "open-finance-context/open-finance-infrastructure/Dockerfile",
    "amanahfi-platform/Dockerfile",
    "templates/microservice/infrastructure/Dockerfile",
    "services/openfinance-banking-metadata-service/Dockerfile",
    "services/openfinance-banking-metadata-service/infrastructure/Dockerfile",
    "services/openfinance-atm-directory-service/infrastructure/Dockerfile",
    "services/openfinance-business-financial-data-service/Dockerfile",
    "services/openfinance-business-financial-data-service/infrastructure/Dockerfile",
    "services/openfinance-consent-authorization-service/Dockerfile",
    "services/openfinance-consent-authorization-service/infrastructure/Dockerfile",
    "services/openfinance-personal-financial-data-service/Dockerfile",
    "services/openfinance-personal-financial-data-service/infrastructure/Dockerfile",
    "services/openfinance-open-products-service/infrastructure/Dockerfile",
    "services/openfinance-confirmation-of-payee-service/infrastructure/Dockerfile",
  ];
  for (const rel of dockerfiles) {
    const content = fs.readFileSync(path.join(REPO_ROOT, rel), "utf8");
    const fromLines = content.split(/\r?\n/).filter((l) => /^\s*FROM\s+/i.test(l));
    assert.ok(fromLines.length > 0, `${rel} must have FROM`);
    for (const fl of fromLines) {
      assert.ok(fl.includes("@sha256:"), `${rel} FROM line must pin @sha256: digest: ${fl}`);
    }
    const userLines = content.split(/\r?\n/).filter((l) => /^\s*USER\s+/i.test(l));
    assert.ok(userLines.length > 0, `${rel} must set non-root USER`);
    const lastUser = userLines[userLines.length - 1].trim();
    assert.ok(!/^USER\s+(root|0)\b/i.test(lastUser), `${rel} final USER must be non-root: ${lastUser}`);
  }
});

test("ELMS-129: Gherkin feature exists", () => {
  assert.ok(
    fs.existsSync(path.join(REPO_ROOT, "docs/features/lend/adm/21_enterprise_elms_gp_blocker_fixes.feature"))
  );
});
