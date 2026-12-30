# ELMS-10 (`ST-017`) — Duplicate & Legacy Folder Ownership Mapping Resolution Audit

- **Card**: `ELMS-10` | **Backlog Story**: `ST-017` (`EP-007` Repository Hygiene, P1, depends on `ST-016`)
- **Family**: `CBDC` | **Repository**: `COPUR/enterprise-loan-management-system`
- **UseCaseId**: `UC-CBDC-BACKLOG` | **FeatureSetId**: `CBDC-FS-BACKLOG` | **FeatureId**: `CBDC-F-10`
- **Gherkin Specification**: [`features/backlog/elms_10.feature`](../../features/backlog/elms_10.feature)
- **Machine-Readable Authority**: [`governance/folder-ownership-mapping.yaml`](../../governance/folder-ownership-mapping.yaml)
- **Validator & CI Wrapper**:
  - [`tools/validation-node/src/bin/folder-ownership-mapping-validator.mjs`](../../tools/validation-node/src/bin/folder-ownership-mapping-validator.mjs)
  - [`tools/validation/validate-folder-ownership-mapping.sh`](../../tools/validation/validate-folder-ownership-mapping.sh)
- **Locked Acceptance Test**: [`tools/validation-node/test/elms-10-folder-ownership-mapping-locked.test.mjs`](../../tools/validation-node/test/elms-10-folder-ownership-mapping-locked.test.mjs) (`chmod 444`, SHA-256 `a0bfc5e5b454f7844773d6e7b5a58ee31d04adaefb8053016be80b6e13e4b206`)

## 1. Functional Sizing (COSMIC / ISO 19761)
- **FP1** Card intake and specification: `1 E + 1 R + 0 W + 1 X = 3 CFP`
- **FP2** Ownership mapping implementation and fail-closed verification: `1 E + 2 R + 1 W + 1 X = 5 CFP`
- **Total Functional Size**: `8 CFP` (`2 E + 3 R + 1 W + 2 X`)
- **Separate Squad Estimate (grooming/velocity-only)**: `3 SP` (Band `S3`)

## 2. Dependency & Non-Overlap Verification
- **`ST-016` (`ELMS-9`, open PR `#207`)**: `governance/folder-ownership-mapping.yaml` resolves every legacy/duplicate folder flagged for `ST-017` (`archive`, `bankwide`, `bank-wide-services`, `infra`, `loan-service`, `payment-service`, `simple-test`, `src`, `standalone-test`, `tdd-test`, `temp-src`, `test-plugin-compatibility`) plus `.tmp_exec`, `.tmp_fbx`, `api`, and `contracts` with **zero file overlap** with PR `#207`.
- **`ELMS-122` / `ELMS-180` (merged PR `#210`)**: Preserves `tools/validation-node/test/elms-122-hygiene-contracts-locked.test.mjs` (`fe5c71ff49193b63d309c3448dda7aa04deafee9e0d2c42cbfe55014bacfbcf0`) and `tools/validation-node/test/elms-180-pr210-ci-fix-locked.test.mjs` (`8b153c81ba88f9477847dc927d1b7c25a4bb7feabc8faa899b77aee178dd27fe`) byte-for-byte unchanged.
- **Downstream Compatibility (28 Dependent Repositories & Open PRs)**: Zero directories or test files were deleted or moved (`0` tests deleted/skipped/weakened), preserving all extraction source paths in `governance/github/organization-topology.yaml` (`infra/terraform`, `api/openapi`, etc.) and avoiding merge conflicts across active feature PRs.

## 3. Resolution Summary (52 Top-Level Directories Checked)
- **34 Standalone Canonical Top-Level Directories + 2 Primary Canonical Pair Targets (`36` Canonical Targets Total)**: Mapped to accountable primary and supporting streams, documented in `docs/architecture/MODULE_OWNERSHIP_MAP.md`, and explicitly protected in `.github/CODEOWNERS`.
- **18 Duplicate / Legacy / Coexisting Pair Entries Resolved**: Every duplicate pair (`infra` -> `infrastructure`, `api` + `contracts` -> `api-contracts`, `bankwide` + `bank-wide-services` -> `common, shared-infrastructure`, `loan-service` -> `loan-context`, `payment-service` -> `payment-context`) and legacy/frozen directory (`archive`, `temp-src`, `src`, `simple-test`, `standalone-test`, `tdd-test`, `test-plugin-compatibility`, `.tmp_exec`, `.tmp_fbx`) is resolved with explicit `classification`, `owningStream`, `supportingOwner`, verified `canonicalTarget` references, residual-file allow-lists (`allowResidualFiles`), and `.github/CODEOWNERS` enforcement.
- **Deprecated Root Guidance Alignment**: Updated `bankwide/README.md` and `bank-wide-services/README.md` to point explicitly to their resolved canonical targets (`common/`, `shared-infrastructure/`) alongside `*-context/` and `services/`.

## 4. Scale, Twelve-Factor, and Fail-Closed Verification
- **Fail-Closed (`@negative`)**: Any unmapped top-level directory, duplicate path entry, missing owner, non-canonical target reference, unexpected residual file in frozen roots, or missing `CODEOWNERS`/`MODULE_OWNERSHIP_MAP.md` entry exits non-zero (`1`) without writing partial report files.
- **Idempotency (`@idempotency`)**: Atomic write-on-change (`writeReportAtomically`) guarantees repeated runs produce byte-identical JSON/stdout outputs with zero duplicate files or side effects.
- **Twelve-Factor & Scale**: Pure offline static validator with bounded top-level directory traversal (`O(N)` over repository metadata, excluding `build/`, `node_modules/`, `.git/`, `.gradle/`), zero runtime hot-path impact, and zero hardcoded secrets or host-specific paths.
