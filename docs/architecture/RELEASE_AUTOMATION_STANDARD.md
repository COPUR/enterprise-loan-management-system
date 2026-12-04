# Release Automation Standardization (`REL-AUTO`)

## Purpose

This document defines the canonical policy-as-code release governance gate implemented in `enterprise-loan-management-system` and specifies the wave-by-wave rollout contract for transformed FinTechBankX target repositories.

## Canonical Control Artifacts

- Release workflow: [release.yml](../../.github/workflows/release.yml)
- GitHub release notes taxonomy: [.github/release.yml](../../.github/release.yml)
- Shell gate entrypoint: [validate-release-governance.sh](../../tools/validation/validate-release-governance.sh)
- Policy-as-code validator: [release-governance-validator.mjs](../../tools/validation-node/src/bin/release-governance-validator.mjs)
- Validator TDD suite: [release-governance-validator.test.mjs](../../tools/validation-node/test/release-governance-validator.test.mjs)
- Repository changelog: [CHANGELOG.md](../../CHANGELOG.md)
- Historical baseline record: [RELEASE_AUTOMATION_BASELINE_2026-03-25.md](../enterprisearchitecture/implementation-development/transformation/outputs/RELEASE_AUTOMATION_BASELINE_2026-03-25.md)

## Policy-as-Code Gate Rules

Every release tag must satisfy all three controls before build publication proceeds:

1. **Strict SemVer 2.0.0 Release Tag**
   - Tag format must match `^v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$`.
   - Leading zeros (such as `v01.0.0`), missing `v` prefix, or `-SNAPSHOT` tags are rejected.
2. **Gradle Version Parity**
   - Version is resolved in order from:
     1. `build.gradle` (Groovy DSL: `version = 'X.Y.Z'`, `version = "X.Y.Z"`, or `version 'X.Y.Z'`)
     2. `build.gradle.kts` (Kotlin DSL: `version = "X.Y.Z"`)
     3. `gradle.properties` fallback (`version=X.Y.Z`) when the build script delegates version declaration
   - Resolved build version must equal the tag version without the `v` prefix (rejecting `-SNAPSHOT` mismatches).
3. **Keep a Changelog Release Entry**
   - `CHANGELOG.md` must exist at repository root.
   - Must contain a level-2 heading matching `## [X.Y.Z]` or `## X.Y.Z` (with optional date suffix).
   - The section under that heading must contain non-empty release notes before the next `## ` heading.

## Release Gate Decision Flow

```mermaid
flowchart TD
    A["Tag Push (vX.Y.Z) or Release Dispatch"] --> B{"Tag matches strict SemVer<br/>v(major).(minor).(patch)?"}
    B -- "No" --> F1["FAIL: Invalid or missing release tag"]
    B -- "Yes" --> C["Resolve build version<br/>(build.gradle -> build.gradle.kts -> gradle.properties)"]
    C --> D{"Build version == tag without 'v'?"}
    D -- "No / SNAPSHOT / Missing" --> F2["FAIL: Build version mismatch or unresolved"]
    D -- "Yes" --> E{"CHANGELOG.md has heading<br/>and non-empty release notes?"}
    E -- "No" --> F3["FAIL: Missing heading or empty changelog section"]
    E -- "Yes" --> G["PASS: Release Governance Gate"]
    G --> H["Build Artifacts & Publish GitHub Release Assets"]
```

## Wave-by-Wave Rollout Target Inventory

Target repositories are governed by [fintechbankx-steady-state-repos.csv](../enterprisearchitecture/implementation-development/transformation/config/fintechbankx-steady-state-repos.csv) (26 transformed repositories). Cross-repository propagation executes via reviewed PRs per wave:

| Rollout Wave | Domain Group | Target Repository Count | Scope in Inventory |
| --- | --- | ---: | --- |
| Wave 1 | Platform Foundation (`fintechbankx-platform-*`) | 6 | Identity, event streaming, service mesh, observability, Terraform, CI/CD templates |
| Wave 2 | Governance & API Contracts (`fintechbankx-governance-*`) | 5 | OpenAPI, AsyncAPI, schema registry, ADR runbooks, enterprise architecture |
| Wave 3 | Open Finance Services (`fintechbankx-openfinance-*`) | 7 | Consent auth, retail/corporate data, ATM directory, open products, payee & banking metadata |
| Wave 4 | Lending & Payments (`fintechbankx-lendingpayments-*`) | 5 | Loan lifecycle, initiation/settlement, bulk orchestration, recurring mandates, request-to-pay |
| Wave 5 | Customer, Risk & Compliance (`fintechbankx-customer-*`, `fintechbankx-riskcompliance-*`) | 3 | Customer profile/KYC core, risk decisioning core, compliance evidence core |

### Per-Repository Adoption Checklist

Each target repository PR adopting this standard must include:

1. `CHANGELOG.md` following Keep a Changelog format (`[Unreleased]` plus latest released version).
2. `tools/validation-node/src/bin/release-governance-validator.mjs` (zero external npm dependencies; runs on Node 22+).
3. `tools/validation-node/test/release-governance-validator.test.mjs` executed in CI with >= 85% coverage.
4. `tools/validation/validate-release-governance.sh` invoked inside `.github/workflows/release.yml` prior to artifact publication.
5. Preflight registration in `tools/validation/validate-governance-preflight.sh` where present.

## Local Verification Commands

```bash
# Run validator unit tests with coverage report
node --test --experimental-test-coverage --test-reporter=spec \
  tools/validation-node/test/release-governance-validator.test.mjs

# Validate a repository checkout against a candidate release tag (text or JSON)
node tools/validation-node/src/bin/release-governance-validator.mjs --root . --tag v1.0.0 --json

# Validate using the shell wrapper (optional 2nd argument targets another repo path)
bash tools/validation/validate-release-governance.sh v1.0.0 /path/to/target-repo

# Verify repository governance preflight and hygiene
bash tools/validation/validate-governance-preflight.sh
bash tools/validation/validate-anonymity-security.sh
bash tools/validation/validate-english-swe-context.sh
```
