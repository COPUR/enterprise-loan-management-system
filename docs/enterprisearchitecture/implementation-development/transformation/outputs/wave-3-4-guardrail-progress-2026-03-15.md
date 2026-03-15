# Wave 3 and Wave 4 Guardrail Progress (2026-03-15)

Planning status is tracked in `/Users/alicopur/Documents/GitHub/enterprise-loan-management-system/docs/enterprisearchitecture/implementation-development/transformation/outputs/pr-ready-backlog-by-team.md` (canonical board). This file is execution evidence only.

## Scope completed
- Enforced CI required checks (`ci/build`, `ci/test`, `ci/security`) on Wave 3 and full Wave 4 target repos.
- Added runnable `required-gates` GitHub Actions workflows.
- Added workspace secret scanning baseline with `gitleaks` and deterministic CI-safe install flow.
- Added guardrail check to disallow generic `Map<String,Object>` payloads in controller classes.
- Added per-module coverage trend artifacts in `ci/test` (JSON + Markdown upload + step summary).
- Applied strict branch protection required checks on `main`, `dev`, `staging` for completed repos (`strict=true`).
- Executed controlled merge runbook for blocked PRs and restored `main` required approvals to `2` after merge.
- Closed stale bootstrap PRs (`#1`, `#2`) in affected repos after superseding changes were merged.
- Updated and closed per-repo backlog tracking issues with implementation and closure checkpoints.

## Wave 3 completed repos
| Repo | PR | CI Status | Branch Protection |
|---|---|---|---|
| `fintechbankx-payments-initiation-settlement-service` | https://github.com/COPUR/fintechbankx-payments-initiation-settlement-service/pull/8 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-payments-recurring-mandates-service` | https://github.com/COPUR/fintechbankx-payments-recurring-mandates-service/pull/7 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-payments-bulk-orchestration-service` | https://github.com/COPUR/fintechbankx-payments-bulk-orchestration-service/pull/7 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-payments-request-to-pay-service` | https://github.com/COPUR/fintechbankx-payments-request-to-pay-service/pull/7 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-lending-loan-lifecycle-service` | https://github.com/COPUR/fintechbankx-lending-loan-lifecycle-service/pull/8 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |

### Wave 3 runtime hardening notes
- Payments initiation, recurring mandates, bulk orchestration, request-to-pay, and lending repos were upgraded from root `NO-SOURCE` false-green behavior to real module execution (`gradle clean check`).
- CI now asserts JUnit XML generation to prevent no-op pass conditions.
- Local release tags pushed after merge:
  - `fintechbankx-payments-initiation-settlement-service`: `v0.3.0`
  - `fintechbankx-payments-initiation-settlement-service`: `v0.3.1`
  - `fintechbankx-payments-recurring-mandates-service`: `v0.4.0`
  - `fintechbankx-payments-recurring-mandates-service`: `v0.4.1`
  - `fintechbankx-payments-bulk-orchestration-service`: `v0.4.0`
  - `fintechbankx-payments-bulk-orchestration-service`: `v0.4.1`
  - `fintechbankx-payments-request-to-pay-service`: `v0.4.0`
  - `fintechbankx-payments-request-to-pay-service`: `v0.4.1`
  - `fintechbankx-lending-loan-lifecycle-service`: `v0.3.0`
  - `fintechbankx-lending-loan-lifecycle-service`: `v0.3.1`

## Wave 4 completed repos (runtime set)
| Repo | PR | CI Status | Branch Protection |
|---|---|---|---|
| `fintechbankx-customer-profile-kyc-service` | https://github.com/COPUR/fintechbankx-customer-profile-kyc-service/pull/4 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-risk-decisioning-service` | https://github.com/COPUR/fintechbankx-risk-decisioning-service/pull/4 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-compliance-evidence-service` | https://github.com/COPUR/fintechbankx-compliance-evidence-service/pull/4 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |

## Wave 4 completed repos (contracts and governance)
| Repo | PR | CI Status | Branch Protection |
|---|---|---|---|
| `fintechbankx-contracts-openapi-catalog` | https://github.com/COPUR/fintechbankx-contracts-openapi-catalog/pull/5 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-contracts-asyncapi-catalog` | https://github.com/COPUR/fintechbankx-contracts-asyncapi-catalog/pull/5 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-contracts-schema-registry` | https://github.com/COPUR/fintechbankx-contracts-schema-registry/pull/5 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-governance-architecture-adr-runbooks` | https://github.com/COPUR/fintechbankx-governance-architecture-adr-runbooks/pull/5 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |
| `fintechbankx-enterprise-architecture` | https://github.com/COPUR/fintechbankx-enterprise-architecture/pull/5 | `ci/build` pass, `ci/test` pass, `ci/security` pass | `main/dev/staging` strict checks enforced |

## OpenAPI guardrail fixes applied
- Added explicit public operation security declaration (`security: []`) for open-data endpoints in:
  - `openapi/atm-directory-service.yaml`
  - `openapi/open-products-service.yaml`
- This removed hard Redocly validation errors while preserving unauthenticated open-data semantics.

## Notes on security gate hardening
- Initial CI failures in `ci/security` were caused by scanning extraction artifacts from `gitleaks` binary installation in the workspace.
- Remediation applied:
  - Install `gitleaks` into a temporary directory.
  - Move only the binary to `/usr/local/bin`.
  - Remove extraction directory before scanning.
  - Keep `.gitleaks.toml` baseline in each repo.

## Current status
- All listed Wave 3 and Wave 4 guardrail PRs are merged.
- No open PRs remain in the 13 targeted repositories.
- `main/dev/staging` branch protections are active with required checks and strict status checks.

## Next execution tasks
1. Add contract drift checks (`oasdiff` + OpenAPI runtime verification) as blocking conditions in `ci/test` for all remaining non-runtime governance repos.
2. Add service-specific resilience/security policy checks (timeouts, retries, circuit breakers, DPoP/FAPI contract tests) to Wave 4 runtime repos.
3. Add per-repo release automation (`version bump + tag + changelog`) as mandatory post-merge release workflow.
4. Start Wave 5 delivery slices (runtime feature implementation) on top of enforced guardrails.
