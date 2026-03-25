# Branch Protection Matrix Audit

## Summary
- Repositories audited: **26**
- Branch rows audited: **78**
- PASS: **52**
- FAIL: **26**

## Rule Set
- Protected branches: `main`, `dev`, `staging`
- Strict required checks must be enabled.
- Required approvals: `main=2`, `dev=1`, `staging=1`
- Required contexts baseline: `ci/build`, `ci/test`, `ci/security`
- Platform repos additionally require: `strict-mtls`.

## Compliance Matrix

| Repository | Branch | Protected | Strict | Approvals (Actual/Expected) | Missing Contexts | Status | Reason |
|---|---|---|---|---|---|---|---|
| `fintechbankx-customer-profile-kyc-core` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-customer-profile-kyc-core` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-customer-profile-kyc-core` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-api-contracts-asyncapi-catalog` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-api-contracts-asyncapi-catalog` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-governance-api-contracts-asyncapi-catalog` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-api-contracts-openapi-catalog` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-api-contracts-openapi-catalog` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-governance-api-contracts-openapi-catalog` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-api-contracts-schema-registry` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-api-contracts-schema-registry` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-governance-api-contracts-schema-registry` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-architecture-enablement-adr-runbooks` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-architecture-enablement-adr-runbooks` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-governance-architecture-enablement-adr-runbooks` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-architecture-enablement-enterprise-architecture` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-governance-architecture-enablement-enterprise-architecture` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-governance-architecture-enablement-enterprise-architecture` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-loan-lifecycle-core` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-loan-lifecycle-core` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-lendingpayments-loan-lifecycle-core` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-initiation-settlement` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-initiation-settlement` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-lendingpayments-payment-orchestration-initiation-settlement` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-lendingpayments-payment-orchestration-recurring-mandates` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-request-to-pay` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-lendingpayments-payment-orchestration-request-to-pay` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-lendingpayments-payment-orchestration-request-to-pay` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-consent-auth-service` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-consent-auth-service` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-openfinance-consent-auth-service` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-corporate-data-business-financial` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-corporate-data-business-financial` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-openfinance-corporate-data-business-financial` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-open-data-atm-directory` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-open-data-atm-directory` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-openfinance-open-data-atm-directory` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-open-data-products-catalog` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-open-data-products-catalog` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-openfinance-open-data-products-catalog` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-payee-metadata-banking-metadata` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-payee-metadata-banking-metadata` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-openfinance-payee-metadata-banking-metadata` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-payee-metadata-payee-verification` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-payee-metadata-payee-verification` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-openfinance-payee-metadata-payee-verification` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-retail-data-personal-financial` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-openfinance-retail-data-personal-financial` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-openfinance-retail-data-personal-financial` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-delivery-iac-cicd-templates` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-delivery-iac-cicd-templates` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-platform-delivery-iac-cicd-templates` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-delivery-iac-terraform-modules` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-delivery-iac-terraform-modules` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-platform-delivery-iac-terraform-modules` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-event-streaming-kafka` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-event-streaming-kafka` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-platform-event-streaming-kafka` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-identity-iam-keycloak-ldap` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-identity-iam-keycloak-ldap` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-platform-identity-iam-keycloak-ldap` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-mesh-security-service-mesh` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-mesh-security-service-mesh` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-platform-mesh-security-service-mesh` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-observability-sre-operations` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-platform-observability-sre-operations` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-platform-observability-sre-operations` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-riskcompliance-compliance-evidence-core` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-riskcompliance-compliance-evidence-core` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-riskcompliance-compliance-evidence-core` | `staging` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-riskcompliance-risk-decisioning-core` | `dev` | Yes | Yes | 1/1 | - | PASS | - |
| `fintechbankx-riskcompliance-risk-decisioning-core` | `main` | Yes | Yes | 0/2 | - | FAIL | insufficient_required_approvals |
| `fintechbankx-riskcompliance-risk-decisioning-core` | `staging` | Yes | Yes | 1/1 | - | PASS | - |

## Source Artifact
- `build/reports/branch-protection/branch-protection-matrix-audit.csv`

