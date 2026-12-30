# ADR-023: CBDC Settlement Timeout Sweep-Back and Reconciliation (ELMS-143)

## Status
Accepted (2026-12-31, ELMS-143; UseCaseId `UC-CB-03`, FeatureSetId `ELMS-FS-23`, FeatureId `ELMS-F23`)

## Context
Digital Dirham settlements that reserve liquidity into escrow (`BOOKED`) can fail to reach external finality before their configured SLA timeout (`timeoutAt`). Without deterministic timeout sweep-back and liquidity reconciliation, CBDC liquidity remains stranded in escrow, violating CBUAE holding-limit and liquidity-conservation controls (`UC-CB-03`).

## Decision

### 1. BIAN Control Record & Explicit State Machine
- **BIAN Service Domain**: `Payment Execution` (`amanahfi-platform/cbdc-journeys`, isolated package `com.amanahfi.cbdc.journeys.timeout`).
- **Control Record**: `CbdcEscrowSettlement` (`cbdc_settlement_escrow_sweeps`, Flyway `V10__cbdc_settlement_timeout_sweep_back.sql`) with `UNIQUE (source_wallet_id, idempotency_key)` and `@Version` optimistic locking.
- **Explicit States (`CbdcEscrowSettlementState`)**: `INITIATED`, `BOOKED`, `SETTLED`, `REVERSED`.
  - `INITIATED -> BOOKED`: reserves AED from source wallet under `PESSIMISTIC_WRITE`, records `ESCROW_RESERVE_DEBIT`, emits `cbdc.escrow.booked.v1`.
  - `BOOKED -> SETTLED`: finalizes strictly when `now <= timeoutAt`; expired escrows fail closed (`409 settlement_timeout_expired`).
  - `BOOKED -> REVERSED`: sweeps back expired escrows (`now > timeoutAt`) atomically to the source wallet, applying reverse-waterfall sweep to the linked deposit account whenever returning funds would exceed the wallet tier's `maxHoldingMinor` (`ESCROW_SWEEP_BACK_CREDIT` + optional `SWEEP_DEPOSIT_CREDIT`), marks `reconciled=true`, and emits `cbdc.escrow.swept-back.v1`.
  - Unexpired sweep-back attempts fail closed (`409 settlement_not_timed_out`) with zero ledger movement and an independent `REQUIRES_NEW` `DENIED` audit record.
  - Repeated sweep-back calls on an already `REVERSED` escrow return `200 OK` (`idempotentReplay=true`) with zero double-credit.

### 2. Bounded Reconciliation & Liquidity Invariant
- `POST /api/v1/cbdc/digital-dirham/escrow-settlements/reconcile` sweeps up to `maxBatchSize` (`<= 100`) expired `BOOKED` escrows via indexed query (`idx_cbdc_escrow_state_timeout`) and returns `CbdcEscrowReconciliationReport`.
- `GET /api/v1/cbdc/digital-dirham/escrow-settlements/reconciliation` executes `@Transactional(readOnly = true)` with keyset cursor pagination (`idx_cbdc_escrow_cursor`, `<= 2` SQL queries) and asserts the liquidity conservation invariant `totalEscrowMinor == totalActiveBookedMinor + totalSettledMinor + totalSweptBackMinor`.

### 3. Twelve-Factor Config & Kill Switch
- Single `@Validated` `CbdcTimeoutSweepProperties` bound from `CBDC_JOURNEYS_TIMEOUT_SWEEP_*` environment variables with kill switch (`enabled=false` default), `defaultTimeoutSeconds <= maxTimeoutSeconds` (`@AssertTrue`), `maxBatchSize` (`1..100`), and `rolloutPercent` (`0..100`).

## Consequences
- Guarantees zero stranded CBDC escrow liquidity, zero double-credit on replay, strict tier-limit compliance via reverse-waterfall sweep-back, and bounded SQL I/O budgets on both write and reconciliation paths.
