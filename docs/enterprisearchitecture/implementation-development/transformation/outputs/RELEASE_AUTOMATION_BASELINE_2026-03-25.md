# Release Automation Baseline (2026-03-25)

## Objective

Introduce policy-as-code controls in release workflow so release creation is blocked when versioning hygiene is violated.

## Implemented Controls

1. **Release governance validator**
   - File: `tools/validation-node/src/bin/release-governance-validator.mjs`
   - Enforces:
     - tag format: `v<major>.<minor>.<patch>`
     - `build.gradle` version equals tag version (without `v`)
     - `CHANGELOG.md` includes heading for the same version

2. **Release workflow enforcement**
   - File: `.github/workflows/release.yml`
   - Added Node setup + validator dependency install
   - Added mandatory step:
     - `bash tools/validation/validate-release-governance.sh`

3. **Unit test coverage for validator**
   - File: `tools/validation-node/test/release-governance-validator.test.mjs`
   - Covers:
     - valid release pass
     - invalid tag format fail
     - version mismatch fail
     - missing changelog entry fail

4. **Repository changelog baseline**
   - File: `CHANGELOG.md`
   - Added baseline structure with `Unreleased` and `1.0.0`.

## Validation Executed

- `npm test --prefix tools/validation-node` (PASS)
- `node --check tools/validation-node/src/bin/release-governance-validator.mjs` (PASS)
- `bash -n tools/validation/validate-release-governance.sh` (PASS)

## Rollout Status

- Root repository baseline: **Implemented**
- Cross-repo wave rollout: **Pending** (tracked as in-progress backlog workstream)
