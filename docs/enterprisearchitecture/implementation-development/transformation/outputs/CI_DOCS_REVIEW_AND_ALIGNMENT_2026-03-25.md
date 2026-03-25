# CI Docs Review and Alignment (2026-03-25)

## Scope

Review CI governance documentation and workflow trigger coverage for the transformation baseline.

## Reviewed Assets

- `.github/workflows/ci.yml`
- `.github/workflows/codeql.yml`
- `.github/workflows/release.yml`
- `.github/workflows/ci-docs-steady-state.yml`
- `.github/workflows/branch-protection-matrix.yml`
- `docs/github-governance-checklist.md`

## Findings

1. Branch trigger drift existed in CI workflows:
   - `ci.yml` and `codeql.yml` were bound to `master/dev/staging` only.
   - Transformation governance and branch-protection matrix are standardized on `main/dev/staging` across canonical target repos.
2. Governance documentation used `master` as the sole primary-branch reference.

## Remediation Applied

1. Added compatibility-safe branch trigger coverage in runtime CI:
   - `ci.yml`: now triggers on `main`, `master`, `dev`, `staging`.
   - `codeql.yml`: now triggers on `main`, `master`, `dev`, `staging`.
2. Updated governance documentation to transition-safe policy:
   - Primary branch documented as `main` (or `master` during migration).
   - Ruleset guidance updated to apply to `main|master`, `dev`, `staging`.
   - Explicit matrix requirement added for minimum checks on all protected branches.

## Validation Executed

- `npm test --prefix tools/validation-node` (PASS)
- `node --check tools/validation-node/src/bin/ci-docs-steady-state-audit.mjs` (PASS)
- `node --check tools/validation-node/src/bin/branch-protection-matrix-audit.mjs` (PASS)

## Operational Note

Release workflow remains tag-driven (`v*`) and is unaffected by branch trigger changes.
