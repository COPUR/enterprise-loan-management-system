# FinTechBankX Repository Health Check

Date: 2026-03-16

## Scope
- Checked all reachable `fintechbankx-*` git repositories under `/Users/alicopur/Documents/GitHub`.
- Validated cleanliness (dirty working tree), active branch, and latest commit.
- Deep-checked `fintechbankx-payments-request-to-pay-service` in both locations.

## Request-To-Pay Check
- `/Users/alicopur/Documents/GitHub/repo-work/fintechbankx-payments-request-to-pay-service`: modular repo with 3 subprojects (domain/application/infrastructure), `gradle test` successful.
- `/Users/alicopur/Documents/GitHub/fintechbankx-wave3/fintechbankx-payments-request-to-pay-service`: scaffold-only parent (no subprojects), root `gradle test` reports `NO-SOURCE` (expected for scaffold).

## Hygiene Normalization Applied
- Added `.gradle/` and `build/` to `.gitignore` for repos that were dirty from local build artifacts.
- Committed and pushed per repo on the existing active branch.

## Inventory
| Repository | Branch | Dirty Files | Last Commit |
| --- | --- | ---: | --- |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-compliance-evidence-service | codex/phase5-contract-fapi-gates | 0 | fc4b18c ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-contracts-openapi-catalog | codex/phase5-contract-fapi-gates | 0 | a06dc71 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-customer-profile-kyc-service | codex/phase5-contract-fapi-gates | 0 | 506fd33 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-lending-loan-lifecycle-service | codex/phase5-contract-fapi-gates | 0 | de76fa9 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-openfinance-atm-directory-service | codex/phase5-contract-fapi-gates | 0 | ae19674 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-openfinance-banking-metadata-service | codex/phase5-contract-fapi-gates | 0 | afe3449 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-openfinance-business-financial-data-service | codex/phase5-contract-fapi-gates | 0 | b515729 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-openfinance-consent-authorization-service | codex/phase5-contract-fapi-gates | 0 | bdf05e4 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-openfinance-open-products-catalog-service | codex/phase5-contract-fapi-gates | 0 | ca93beb ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-openfinance-payee-verification-service | codex/phase5-contract-fapi-gates | 0 | 06e0b6a ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-openfinance-personal-financial-data-service | codex/phase5-contract-fapi-gates | 0 | efd0907 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-payments-initiation-settlement-service | codex/phase5-contract-fapi-gates | 0 | a26343f ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-phase5/fintechbankx-risk-decisioning-service | codex/phase5-contract-fapi-gates | 0 | 31e6c27 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave2-ref/fintechbankx-openfinance-consent-authorization-service | main | 0 | b2bcc6c chore(migration): seed granular sources from monorepo (#3) |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave3/fintechbankx-lending-loan-lifecycle-service | codex/wave3-guardrails | 0 | a4fb641 chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave3/fintechbankx-payments-bulk-orchestration-service | codex/wave3-guardrails | 0 | 2a89a4d chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave3/fintechbankx-payments-initiation-settlement-service | codex/wave3-guardrails | 0 | c1d1182 chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave3/fintechbankx-payments-recurring-mandates-service | codex/wave3-guardrails | 0 | 9b538bc chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave3/fintechbankx-payments-request-to-pay-service | codex/wave3-guardrails | 0 | 6cf06ba chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4-catalogs/fintechbankx-contracts-asyncapi-catalog | codex/wave4-guardrails | 0 | 1182405 ci: enforce wave4 required gates and security baseline |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4-catalogs/fintechbankx-contracts-openapi-catalog | codex/wave4-guardrails | 0 | f9e71b6 ci: enforce wave4 required gates and security baseline |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4-catalogs/fintechbankx-contracts-schema-registry | codex/wave4-guardrails | 0 | 5b04b12 ci: enforce wave4 required gates and security baseline |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4-catalogs/fintechbankx-enterprise-architecture | codex/wave4-guardrails | 0 | 0b53378 ci: enforce wave4 required gates and security baseline |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4-catalogs/fintechbankx-governance-architecture-adr-runbooks | codex/wave4-guardrails | 0 | 3da2f25 ci: enforce wave4 required gates and security baseline |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4/fintechbankx-compliance-evidence-service | codex/wave4-guardrails | 0 | 177941b chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4/fintechbankx-customer-profile-kyc-service | codex/wave4-guardrails | 0 | 8cf52dc chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/fintechbankx-wave4/fintechbankx-risk-decisioning-service | codex/wave4-guardrails | 0 | 512c7c9 chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-lending-loan-lifecycle-service | codex/wave3-coverage-trend-artifacts | 0 | 0c1493d ci: add per-module coverage trend artifacts |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-openfinance-atm-directory-service | codex/phase2-wave1-atm-directory-slice | 0 | 23fc9d2 chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-openfinance-banking-metadata-service | codex/wave2-fix-port-interfaces-metadata | 0 | 95cd371 fix(banking-metadata): restore ports, scope tests, and enforce strict build |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-openfinance-business-financial-data-service | codex/wave2-fix-port-interfaces-business | 0 | 1d036f1 fix(business-financial-data): restore missing output ports and enforce strict build |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-openfinance-consent-authorization-service | main | 0 | 410c6b7 ci: add phase5 OpenAPI diff and FAPI/DPoP guardrails (#7) |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-openfinance-open-products-catalog-service | codex/phase2-wave1-open-products-slice | 0 | 8f3f02a chore(gitignore): ignore local gradle and build artifacts |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-openfinance-payee-verification-service | codex/phase2-wave1-payee-verification-slice | 0 | b05571c chore(ci): resolve rebase conflict with main guardrails |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-openfinance-personal-financial-data-service | codex/wave2-fix-port-interfaces-personal | 0 | 25d76c4 fix(personal-financial-data): restore missing output ports and enforce strict build |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-payments-bulk-orchestration-service | codex/wave3-coverage-trend-artifacts | 0 | 31e7d16 ci: add per-module coverage trend artifacts |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-payments-initiation-settlement-service | codex/wave3-coverage-trend-artifacts | 0 | 86df595 ci: add per-module coverage trend artifacts |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-payments-recurring-mandates-service | codex/wave3-coverage-trend-artifacts | 0 | 507353b ci: add per-module coverage trend artifacts |
| /Users/alicopur/Documents/GitHub/repo-work/fintechbankx-payments-request-to-pay-service | codex/wave3-coverage-trend-artifacts | 0 | c183b2c ci: add per-module coverage trend artifacts |

## Result
- All discovered `fintechbankx-*` repos are now clean (`dirty=0`).
- Wave repos and `repo-work` repos remain intentionally separate: wave directories contain scaffold/stage snapshots, while `repo-work` holds active modular implementations.
