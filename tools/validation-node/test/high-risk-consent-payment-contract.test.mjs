import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

import {
  loadYaml,
  validateContractManifest,
} from "../src/bin/provider-consumer-contract-validator.mjs";

const testDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(testDir, "../../..");
const manifestRelPath = "api/contracts/consumer-provider-core.yaml";

const REQUIRED_HIGH_RISK_CONTRACTS = [
  {
    contractId: "consent-create-consent",
    providerSpec: "api/openapi/consent-authorization-service.yaml",
    method: "post",
    path: "/consents",
    successStatus: "201",
    responseSchemaRef: "#/components/schemas/ConsentResponse",
    requiredParameters: ["Authorization", "DPoP", "X-FAPI-Interaction-ID"],
    requiredResponseFields: [
      "consentId",
      "customerId",
      "participantId",
      "status",
      "scopes",
      "purpose",
      "createdAt",
      "expiresAt",
    ],
  },
  {
    contractId: "consent-authorize-consent",
    providerSpec: "api/openapi/consent-authorization-service.yaml",
    method: "post",
    path: "/consents/{ConsentId}/authorize",
    successStatus: "200",
    responseSchemaRef: "#/components/schemas/ConsentResponse",
    requiredParameters: ["Authorization", "DPoP", "X-FAPI-Interaction-ID"],
    requiredResponseFields: ["consentId", "status", "authorizedAt", "active"],
  },
  {
    contractId: "consent-revoke-consent",
    providerSpec: "api/openapi/consent-authorization-service.yaml",
    method: "patch",
    path: "/consents/{ConsentId}/revoke",
    successStatus: "200",
    responseSchemaRef: "#/components/schemas/ConsentResponse",
    requiredParameters: ["Authorization", "DPoP", "X-FAPI-Interaction-ID"],
    requiredResponseFields: [
      "consentId",
      "status",
      "revokedAt",
      "revocationReason",
      "active",
    ],
  },
  {
    contractId: "payment-process-payment",
    providerSpec: "api/openapi/payment-context.yaml",
    method: "post",
    path: "/api/v1/payments",
    successStatus: "201",
    responseSchemaRef: "#/components/schemas/PaymentResponse",
    requiredParameters: ["Authorization", "DPoP", "X-FAPI-Interaction-ID"],
    requiredResponseFields: [
      "paymentId",
      "customerId",
      "fromAccountId",
      "toAccountId",
      "amount",
      "fee",
      "totalAmount",
      "currency",
      "paymentType",
      "status",
      "createdAt",
      "lastModifiedAt",
    ],
  },
  {
    contractId: "payment-confirm-payment",
    providerSpec: "api/openapi/payment-context.yaml",
    method: "post",
    path: "/api/v1/payments/{paymentId}/confirm",
    successStatus: "200",
    responseSchemaRef: "#/components/schemas/PaymentResponse",
    requiredParameters: ["Authorization", "DPoP", "X-FAPI-Interaction-ID"],
    requiredResponseFields: [
      "paymentId",
      "status",
      "completedAt",
      "lastModifiedAt",
    ],
  },
  {
    contractId: "payment-refund-payment",
    providerSpec: "api/openapi/payment-context.yaml",
    method: "post",
    path: "/api/v1/payments/{paymentId}/refund",
    successStatus: "200",
    responseSchemaRef: "#/components/schemas/PaymentResponse",
    requiredParameters: ["Authorization", "DPoP", "X-FAPI-Interaction-ID"],
    requiredResponseFields: ["paymentId", "status", "lastModifiedAt"],
  },
];

test("consumer-provider-core manifest defines and validates high-risk consent and payment contracts", () => {
  const manifest = loadYaml(path.join(repoRoot, manifestRelPath));
  assert.ok(manifest && Array.isArray(manifest.contracts), "contracts manifest must exist");

  const byId = new Map(
    manifest.contracts.map((entry) => [entry.contractId, entry]),
  );

  for (const expected of REQUIRED_HIGH_RISK_CONTRACTS) {
    const entry = byId.get(expected.contractId);
    assert.ok(entry, `Missing high-risk API contract entry: ${expected.contractId}`);
    assert.equal(entry.providerSpec, expected.providerSpec);
    assert.equal(entry.operation?.method, expected.method);
    assert.equal(entry.operation?.path, expected.path);
    assert.equal(String(entry.expected?.successStatus), expected.successStatus);
    assert.equal(entry.expected?.responseSchemaRef, expected.responseSchemaRef);

    for (const header of expected.requiredParameters) {
      assert.ok(
        entry.expected?.requiredParameters?.includes(header),
        `${expected.contractId}: must require FAPI2 header ${header}`,
      );
    }
    for (const field of expected.requiredResponseFields) {
      assert.ok(
        entry.expected?.requiredResponseFields?.includes(field),
        `${expected.contractId}: must require response field ${field}`,
      );
    }
  }

  const issues = validateContractManifest(repoRoot, manifestRelPath);
  assert.deepEqual(issues, []);
});

test("high-risk consent and payment OpenAPI specs stay backed by executable contract test classes", () => {
  const consentContractTest = path.join(
    repoRoot,
    "services/openfinance-consent-authorization-service/src/test/java/com/enterprise/openfinance/consentauthorization/infrastructure/contract/HighRiskConsentContractTest.java",
  );
  const paymentContractTest = path.join(
    repoRoot,
    "payment-context/payment-infrastructure/src/test/java/com/bank/payment/infrastructure/contract/HighRiskPaymentContractTest.java",
  );
  assert.equal(
    fs.existsSync(consentContractTest),
    true,
    "HighRiskConsentContractTest.java must exist",
  );
  assert.equal(
    fs.existsSync(paymentContractTest),
    true,
    "HighRiskPaymentContractTest.java must exist",
  );
});
