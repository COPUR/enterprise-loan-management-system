# ADR-025: Next-Generation RTGS Integration (Montran) — High-Value Settlement & DD-01 CBDC Mint/Burn Readiness

- **Status**: Accepted (Upcoming Readiness Architecture)
- **Date**: 2026-12-31
- **Card**: `ELMS-103` (`UC-CBDC-BACKLOG` / `CBDC-FS-BACKLOG` / `CBDC-F-103`)
- **Module**: `amanahfi-platform/cbdc-journeys` (`com.amanahfi.cbdc.journeys.rtgs`)

## Context

On 17 December 2026, the Central Bank of the UAE (CBUAE) signed an agreement with Montran to implement the UAE's next-generation Real-Time Gross Settlement (RTGS) platform (`CBUAE-MONTRAN-RTGS`). This directly impacts **DD-01** (Digital Dirham wholesale issuance/mint to Licensed Financial Institutions and redemption/burn back to LFI RTGS reserve accounts). Because the agreement is signed while the public Montran RTGS technical API specification and migration timeline are not yet published, the platform must:
1. Default fail-closed (`readinessStatus=AGREEMENT_SIGNED_SPEC_PENDING`, `enabled=false`, `dryRun=true`) so zero live RTGS calls occur prematurely.
2. Provide an ISO 20022 `pacs.009.001.10` readiness adapter and BIAN Control Record state machine (`INITIATED -> BOOKED -> SETTLED | REVERSED`) for `MINT_ISSUANCE`, `BURN_REDEMPTION`, and `HIGH_VALUE_LIQUIDITY_TRANSFER` in `SANDBOX_READINESS_ACTIVE` dry-run mode.
3. Enforce strict DD-01 central-bank accounting: never mint Digital Dirham before Montran RTGS confirms reserve settlement (`SETTLED`), always debit Digital Dirham under `PESSIMISTIC_WRITE` before releasing RTGS reserves on burn (`BOOKED`), and automatically execute idempotent saga reversal (`RTGS_REVERSAL_CREDIT`) on bridge failure.

## Decision

- **Domain & Control Record**: `CbdcRtgsLiquidityRail`, `CbdcRtgsOperationType`, `CbdcRtgsReadinessStatus`, `CbdcRtgsControlState`, and `CbdcRtgsInstruction` persisted in `cbdc_montran_rtgs_instructions` (`Flyway V12`) with `UNIQUE (platform_code, idempotency_key)` and keyset pagination indexes.
- **Single-Domain Local Transactions & Dual Control**: `CbdcMontranRtgsTransactionalSteps` commits each state transition in its own `READ_COMMITTED` transaction (`rollbackFor = CbdcRtgsBusinessException.class`). Instructions above `dualControlThresholdMinor` enter `INITIATED` hold (`cbdc.rtgs.montran.held.v1`) requiring a distinct `cbdc-compliance-officer` maker-checker review (`POST /instructions/{instructionId}/review`).
- **Independent Audit & Twelve-Factor Config**: `CbdcMontranRtgsAuditWriter` writes `REQUIRES_NEW` audit decisions for every allowed, held, compensated, and fail-closed denied attempt. `CbdcMontranRtgsProperties` (`amanahfi.cbdc.journeys.montran-rtgs`) centralizes kill switch, staged rollout percentage, mTLS live-transport validation, and per-endpoint SQL query/latency budgets (`maxQueriesPerOperation`, `maxLatencyMs`).

## Consequences

- Full DD-01 mint/burn readiness is verified end to end via Cucumber acceptance tests, locked tests, and Hibernate SQL I/O budget assertions while keeping live transport strictly fail-closed until CBUAE publishes the ratified Montran RTGS specification.
- Zero cross-family dependencies (`zeroCrossFamilyRuntime: true`).
