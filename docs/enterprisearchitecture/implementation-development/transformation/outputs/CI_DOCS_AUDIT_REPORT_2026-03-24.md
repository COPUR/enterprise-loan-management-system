# CI Docs Audit Report (2026-03-24)

## Scope

Audit of canonical FinTechBankX repositories for CI and publication documentation controls.

## Summary

- Repositories audited: **26**
- Core CI gate baseline (`required-gates.yml` + `publication-guardrails.yml` + README CI reference): **26/26**
- CONTRIBUTING CI policy baseline (`CONTRIBUTING.md` + CI/check references): **20/26**
- Documentation pack baseline (`docs/README.md` + `docs/publication/PUBLICATION_GUARDRAILS.md`): **13/26**
- Strict mTLS workflow presence (`strict-mtls-enforcement.yml`): **12/26**

## Missing Controls

### Missing `CONTRIBUTING.md`

- `fintechbankx-governance-api-contracts-asyncapi-catalog`
- `fintechbankx-governance-api-contracts-schema-registry`
- `fintechbankx-governance-architecture-enablement-adr-runbooks`
- `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration`
- `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates`
- `fintechbankx-lendingpayments-payment-orchestration-request-to-pay`

### Missing `docs/README.md`

- `fintechbankx-governance-api-contracts-asyncapi-catalog`
- `fintechbankx-governance-api-contracts-schema-registry`
- `fintechbankx-governance-architecture-enablement-adr-runbooks`
- `fintechbankx-governance-architecture-enablement-enterprise-architecture`
- `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration`
- `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates`
- `fintechbankx-lendingpayments-payment-orchestration-request-to-pay`
- `fintechbankx-platform-delivery-iac-cicd-templates`
- `fintechbankx-platform-delivery-iac-terraform-modules`
- `fintechbankx-platform-event-streaming-kafka`
- `fintechbankx-platform-identity-iam-keycloak-ldap`
- `fintechbankx-platform-mesh-security-service-mesh`
- `fintechbankx-platform-observability-sre-operations`

### Missing `docs/publication/PUBLICATION_GUARDRAILS.md`

- `fintechbankx-governance-api-contracts-asyncapi-catalog`
- `fintechbankx-governance-api-contracts-schema-registry`
- `fintechbankx-governance-architecture-enablement-adr-runbooks`
- `fintechbankx-governance-architecture-enablement-enterprise-architecture`
- `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration`
- `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates`
- `fintechbankx-lendingpayments-payment-orchestration-request-to-pay`
- `fintechbankx-platform-delivery-iac-cicd-templates`
- `fintechbankx-platform-delivery-iac-terraform-modules`
- `fintechbankx-platform-event-streaming-kafka`
- `fintechbankx-platform-identity-iam-keycloak-ldap`
- `fintechbankx-platform-mesh-security-service-mesh`
- `fintechbankx-platform-observability-sre-operations`

## Repository Matrix

| Repository | Required Gates | Publication Guardrails | Strict mTLS Workflow | CONTRIBUTING | docs/README | Publication Doc | README CI Ref | CONTRIBUTING CI Ref |
|---|---|---|---|---|---|---|---|---|
| `fintechbankx-customer-profile-kyc-core` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-governance-api-contracts-asyncapi-catalog` | Yes | Yes | Yes | No | No | No | Yes | No |
| `fintechbankx-governance-api-contracts-openapi-catalog` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-governance-api-contracts-schema-registry` | Yes | Yes | Yes | No | No | No | Yes | No |
| `fintechbankx-governance-architecture-enablement-adr-runbooks` | Yes | Yes | Yes | No | No | No | Yes | No |
| `fintechbankx-governance-architecture-enablement-enterprise-architecture` | Yes | Yes | No | Yes | No | No | Yes | Yes |
| `fintechbankx-lendingpayments-loan-lifecycle-core` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration` | Yes | Yes | Yes | No | No | No | Yes | No |
| `fintechbankx-lendingpayments-payment-orchestration-initiation-settlement` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates` | Yes | Yes | Yes | No | No | No | Yes | No |
| `fintechbankx-lendingpayments-payment-orchestration-request-to-pay` | Yes | Yes | Yes | No | No | No | Yes | No |
| `fintechbankx-openfinance-consent-auth-service` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-openfinance-corporate-data-business-financial` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-openfinance-open-data-atm-directory` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-openfinance-open-data-products-catalog` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-openfinance-payee-metadata-banking-metadata` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-openfinance-payee-metadata-payee-verification` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-openfinance-retail-data-personal-financial` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-platform-delivery-iac-cicd-templates` | Yes | Yes | Yes | Yes | No | No | Yes | Yes |
| `fintechbankx-platform-delivery-iac-terraform-modules` | Yes | Yes | Yes | Yes | No | No | Yes | Yes |
| `fintechbankx-platform-event-streaming-kafka` | Yes | Yes | Yes | Yes | No | No | Yes | Yes |
| `fintechbankx-platform-identity-iam-keycloak-ldap` | Yes | Yes | Yes | Yes | No | No | Yes | Yes |
| `fintechbankx-platform-mesh-security-service-mesh` | Yes | Yes | Yes | Yes | No | No | Yes | Yes |
| `fintechbankx-platform-observability-sre-operations` | Yes | Yes | Yes | Yes | No | No | Yes | Yes |
| `fintechbankx-riskcompliance-compliance-evidence-core` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |
| `fintechbankx-riskcompliance-risk-decisioning-core` | Yes | Yes | No | Yes | Yes | Yes | Yes | Yes |

## Source Artifact

- `docs/enterprisearchitecture/implementation-development/transformation/outputs/ci-docs-audit-2026-03-24.csv`
