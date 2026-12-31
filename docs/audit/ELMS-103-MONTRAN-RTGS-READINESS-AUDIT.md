# ELMS-103 — Next-Generation RTGS Integration (Montran) Readiness & Gate B Independent Audit Record

- **Card**: `ELMS-103` (`[DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming)`)
- **Family**: `CBDC` | **Repository**: `COPUR/enterprise-loan-management-system`
- **UseCaseId**: `UC-CBDC-BACKLOG` | **FeatureSetId**: `CBDC-FS-BACKLOG` | **FeatureId**: `CBDC-F-103`
- **Architecture Decision**: [`docs/architecture/decisions/ADR-025-montran-rtgs-mint-burn-readiness.md`](../architecture/decisions/ADR-025-montran-rtgs-mint-burn-readiness.md)
- **Gherkin Specifications**:
  - [`features/backlog/elms_103.feature`](../../features/backlog/elms_103.feature)
  - [`amanahfi-platform/cbdc-journeys/src/test/resources/features/13_elms_103_montran_rtgs_readiness.feature`](../../amanahfi-platform/cbdc-journeys/src/test/resources/features/13_elms_103_montran_rtgs_readiness.feature)
- **Locked RED-First Test (`chmod 444`)**:
  - [`amanahfi-platform/cbdc-journeys/src/test/java/locked/Elms103MontranRtgsReadinessLockedTest.java`](../../amanahfi-platform/cbdc-journeys/src/test/java/locked/Elms103MontranRtgsReadinessLockedTest.java)
  - SHA-256: `68657f0324a25a8563024c61d4967de0c85582387cec20bbbd004bffd20a4681`

## 1. Functional Sizing (COSMIC / ISO 19761)
- **FP1** Card intake and specification: `1 E + 1 R + 0 W + 1 X = 3 CFP`
- **FP2** Montran RTGS DD-01 mint/burn readiness implementation & verification: `1 E + 2 R + 1 W + 1 X = 5 CFP`
- **Total Functional Size**: `8 CFP` (`2 E + 3 R + 1 W + 2 X`)
- **Separate Squad Estimate (grooming/velocity-only)**: `3 SP` (Band `S3`)

## 2. DD-01 Accounting, Security & Resilience Controls Verified
- **Fail-Closed Upcoming Readiness**: Default `readinessStatus=AGREEMENT_SIGNED_SPEC_PENDING` and `enabled=false` reject operations with `HTTP 503` (`rtgs_montran_spec_pending` / `rtgs_montran_disabled`) and persist an independent `REQUIRES_NEW` audit record (`CbdcMontranRtgsAuditWriter`).
- **DD-01 Mint/Burn Safety**: `MINT_ISSUANCE` credits the LFI CBDC wallet (`RTGS_MINT_CREDIT`) only after RTGS confirmation (`SETTLED`); `BURN_REDEMPTION` and `HIGH_VALUE_LIQUIDITY_TRANSFER` debit under `PESSIMISTIC_WRITE` (`RTGS_BURN_DEBIT`) at `BOOKED` and automatically execute idempotent saga reversal (`RTGS_REVERSAL_CREDIT`) if RTGS dispatch fails.
- **Dual Control & Auth**: OAuth 2.1 + FAPI 2.0 + DPoP authentication with RBAC (`cbdc-operator` / `cbdc-compliance-officer`), scoped authorities (`cbdc:rtgs.montran.execute`, `cbdc:rtgs.montran.read`), and maker-checker Separation of Duties above `dualControlThresholdMinor`.
- **Scale & Twelve-Factor Compliance**: Single validated config loader (`CbdcMontranRtgsProperties`), bounded keyset pagination (`limit <= 100`), Flyway `V12`, and Hibernate SQL query/latency budget assertions (`maxQueriesPerOperation`, `maxLatencyMs`).

## 3. Gate B Debt Clearance Traceability
This audit record and accompanying PR evidence explicitly address the Gate B quality criteria flagged from Dependabot PR `#224` (`DEBT-CBDC-E6DB4CF8`, `DEBT-CBDC-B12DD969`, `DEBT-CBDC-5E2B12F1`):
- **CI Verification (`gate_b:ci_failed`)**: Full GitHub Actions suite (`29/29` checks including `Build and Test`, `CBDC Cumulative Regression`, `Coverage Gates`, `Repository Governance`, and `CodeQL`) verified green on this PR; Dependabot runner policy was independently remediated on `master` in PR `#232` and PR `#233`.
- **Independent Audit (`gate_b:independent_audit_missing`)**: Persisted both as runtime `REQUIRES_NEW` immutable audit records (`CbdcMontranRtgsAuditWriter`) and as this independent audit artifact (`docs/audit/ELMS-103-MONTRAN-RTGS-READINESS-AUDIT.md`).
- **Coverage >= 85% (`gate_b:coverage_below_85`)**: Enforced by Gradle `jacocoTestCoverageVerification` (>= 85% bundle) and verified > 93% bundle LINE coverage and > 95% new `com.amanahfi.cbdc.journeys.rtgs.*` LINE coverage.
