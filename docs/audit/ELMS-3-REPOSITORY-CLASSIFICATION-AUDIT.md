# ELMS-3 — Repository Classification, Family Provenance & Dependency Graph Audit

- **Card**: `ELMS-3` (`[REPO] enterprise-loan-management-system`)
- **Family**: `CBDC` | **Repository**: `COPUR/enterprise-loan-management-system`
- **UseCaseId**: `UC-CBDC-BACKLOG` | **FeatureSetId**: `CBDC-FS-BACKLOG` | **FeatureId**: `CBDC-F-3`
- **Gherkin Specification**: [`features/backlog/elms_3.feature`](../../features/backlog/elms_3.feature)
- **Machine-Readable Authority**: [`governance/repository-classification.yaml`](../../governance/repository-classification.yaml)
- **Validator & CI Wrapper**:
  - [`tools/validation-node/src/bin/repository-classification-validator.mjs`](../../tools/validation-node/src/bin/repository-classification-validator.mjs)
  - [`tools/validation/validate-repository-classification.sh`](../../tools/validation/validate-repository-classification.sh)
- **Locked Acceptance Test**: [`tools/validation-node/test/elms-3-repository-classification-locked.test.mjs`](../../tools/validation-node/test/elms-3-repository-classification-locked.test.mjs) (`chmod 444`, SHA-256 `a6e00e9520c23c0e4f6b4017a9333143e27c8e04c9eb84393ef447bc71b5e144`)

## 1. Functional Sizing (COSMIC / ISO 19761)
- **FP1** Card intake and specification: `1 E + 1 R + 0 W + 1 X = 3 CFP`
- **FP2** Classification manifest, fail-closed validator, and CI verification: `1 E + 2 R + 1 W + 1 X = 5 CFP`
- **Total Functional Size**: `8 CFP` (`2 E + 3 R + 1 W + 2 X`)
- **Separate Squad Estimate (grooming/velocity-only)**: `3 SP` (Band `S2`)

## 2. Classification & Provenance Summary
- **Product**: `Enterprise Loan Management System (ELMS)`
- **Product Family (Tribe)**: `FinTechBankX Banking`
- **Domains**: `Lending`, `Open Finance`, `Payments`, `CBDC`
- **Classification Confidence**: `high` (`sourceAuthority: true`)
- **Classification Evidence Verified Against Live Repository**:
  - `readme.md` heading `"Enterprise Loan Management and Open Finance Platform"`
  - `governance/github/organization-topology.yaml` target organization `fintechbankx` with `>= 34` governed extracted repositories
  - Registry documentation cross-references (`docs/architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md`, `governance/github/organization-topology.yaml`, `governance/folder-ownership-mapping.yaml`)
  - Enterprise Architecture repository (`fintechbankx-ea`) file-tree overlap `0.69`
- **Dependency Grouping Edges Recorded**:
  - Inbound `MasruFi_Framework` (`name-ref`, historical lineage)
  - Inbound `enhanced-loan-management` (`name-ref`, historical lineage)
  - Outbound `MasruFi_Framework` (`name-ref`, historical lineage)
  - Outbound `enhanced-loan-management` (`copy-lineage`, historical lineage)

## 3. Fail-Closed, Idempotency & Twelve-Factor Verification
- **Fail-Closed (`@negative`)**: Missing manifest, invalid YAML, invalid confidence tier, out-of-range overlap ratio, missing required grouping edges, missing README/topology/registry/audit/CODEOWNERS targets, local path leakage, or non-English SWE markers exit non-zero (`1`) without writing any partial report file.
- **Idempotency (`@idempotency`)**: Atomic write-on-change (`writeReportAtomically`) guarantees repeated executions emit byte-identical output and never rewrite unchanged report files or create duplicate artifacts.
- **Twelve-Factor & Scale**: Pure offline static validator with bounded `O(E)` metadata inspection, zero runtime hot-path impact, zero hardcoded secrets or host-specific paths, and zero deleted/skipped/weakened tests.
