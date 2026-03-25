# CI Docs Steady-State Audit (2026-03-25)

## Summary
- Repositories audited: **26**
- Steady-state PASS: **26**
- Steady-state FAIL: **0**
- Strict mTLS expected repos: **6**
- Strict mTLS present on expected repos: **6/6**

## Rule Set
- Required in all repos: `required-gates.yml`, `publication-guardrails.yml`, `CONTRIBUTING.md`, `docs/README.md`, `docs/publication/PUBLICATION_GUARDRAILS.md`, README CI reference, CONTRIBUTING CI/check reference.
- Required in platform repos (`fintechbankx-platform-*`): `strict-mtls-enforcement.yml`.

## Compliance Matrix
| Repository | Required Gates | Publication Guardrails | CONTRIBUTING | docs/README | Publication Doc | README CI Ref | CONTRIBUTING CI Ref | Strict mTLS Expected | Strict mTLS Present | Status |
|---|---|---|---|---|---|---|---|---|---|---|
| `fintechbankx-customer-profile-kyc-core` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-governance-api-contracts-asyncapi-catalog` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | Yes | PASS |
| `fintechbankx-governance-api-contracts-openapi-catalog` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-governance-api-contracts-schema-registry` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | Yes | PASS |
| `fintechbankx-governance-architecture-enablement-adr-runbooks` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | Yes | PASS |
| `fintechbankx-governance-architecture-enablement-enterprise-architecture` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-lendingpayments-loan-lifecycle-core` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | Yes | PASS |
| `fintechbankx-lendingpayments-payment-orchestration-initiation-settlement` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | Yes | PASS |
| `fintechbankx-lendingpayments-payment-orchestration-request-to-pay` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | Yes | PASS |
| `fintechbankx-openfinance-consent-auth-service` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-openfinance-corporate-data-business-financial` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-openfinance-open-data-atm-directory` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-openfinance-open-data-products-catalog` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-openfinance-payee-metadata-banking-metadata` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-openfinance-payee-metadata-payee-verification` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-openfinance-retail-data-personal-financial` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-platform-delivery-iac-cicd-templates` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | PASS |
| `fintechbankx-platform-delivery-iac-terraform-modules` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | PASS |
| `fintechbankx-platform-event-streaming-kafka` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | PASS |
| `fintechbankx-platform-identity-iam-keycloak-ldap` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | PASS |
| `fintechbankx-platform-mesh-security-service-mesh` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | PASS |
| `fintechbankx-platform-observability-sre-operations` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | Yes | PASS |
| `fintechbankx-riskcompliance-compliance-evidence-core` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |
| `fintechbankx-riskcompliance-risk-decisioning-core` | Yes | Yes | Yes | Yes | Yes | Yes | Yes | No | No | PASS |

## Source Artifact
- `docs/enterprisearchitecture/implementation-development/transformation/outputs/ci-docs-steady-state-audit-2026-03-25.csv`