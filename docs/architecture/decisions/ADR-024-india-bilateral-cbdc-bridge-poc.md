# ADR-024: Bilateral CBDC Bridge Proof of Concept with India (CBUAE Digital Dirham <-> RBI Digital Rupee)

- **Status**: Accepted
- **Date**: 2026-12-31
- **Card**: `ELMS-64` (`UC-CBDC-BACKLOG` / `CBDC-FS-BACKLOG` / `CBDC-F-64`)
- **Module**: `amanahfi-platform/cbdc-journeys` (`com.amanahfi.cbdc.journeys.indiabridge`)

## Context

A strategic pillar of the UAE Central Bank Digital Currency (Digital Dirham) programme is proof-of-concept work for bilateral CBDC bridges with India (`CBUAE` Digital Dirham `AED` <-> Reserve Bank of India `RBI` Digital Rupee `INR` / e-INR). Because the UAE-India bilateral bridge is in the announced PoC roadmap stage, the system must:
1. Exercise FX quoting (`AED -> INR`), AML/sanctions compliance screening, maker-checker HITL review, and PvP settlement end to end on a deterministic simulated ledger (`dry-run=true`, `pocStatus=POC_SIMULATION_ACTIVE`).
2. Fail closed (`HTTP 503`) whenever the feature flag kill switch is disabled, when `pocStatus=ANNOUNCED_POC_SPEC_PENDING` or `SUSPENDED_CIRCUIT_BREAKER`, or when `dry-run=false` without HTTPS + mTLS transport configuration.
3. Enforce BIAN Payment Execution Control Record rules (`INITIATED -> BOOKED -> SETTLED | REVERSED`) across distinct `READ_COMMITTED` transactions with `PESSIMISTIC_WRITE` wallet locking, independent `REQUIRES_NEW` audit records, transactional outbox CloudEvents, and bounded SQL I/O budgets.

## Decision

- **Corridor & FX Quote Domain Model**: `CbdcIndiaBridgeCorridor` (`UAE-IN`, `CBUAE <-> RBI`, `AED -> INR`) issues and validates bounded-TTL `CbdcIndiaBridgeFxQuote` quotes (`POST /api/v1/cbdc/digital-dirham/india-bridge/quotes`). Expired or mismatched quotes fail closed with `422`.
- **BIAN Single-Domain Transactions & Saga Compensation**:
  - **Initiate (`INITIATED`)**: Validates wallet state, compliance screening (`DryRunIndiaBridgeSanctionsAdapter`), and HITL threshold, committing the Control Record in `cbdc_india_bridge_settlements` (`Flyway V11`). Held transfers emit `cbdc.india.bridge.held.v1` and await distinct `cbdc-compliance-officer` maker-checker review.
  - **Book (`BOOKED`)**: Separate `READ_COMMITTED` transaction locks the source wallet with `PESSIMISTIC_WRITE`, debits `AED`, and inserts an immutable `INDIA_BRIDGE_DEBIT` ledger entry.
  - **Off-Transaction PvP Bridge Dispatch & Settle/Reverse (`SETTLED` / `REVERSED`)**: Invokes `CbdcIndiaBridgeGatewayPort` outside any DB transaction. On confirmation, transitions `BOOKED -> SETTLED` and emits `cbdc.india.bridge.settled.v1`. On gateway failure, executes idempotent saga compensation `BOOKED -> REVERSED`, refunding `AED` with `INDIA_BRIDGE_REVERSAL_CREDIT` and emitting `cbdc.india.bridge.reversed.v1`.
- **Single Validated Config & Scale Budgets**: `CbdcIndiaBridgeProperties` (`amanahfi.cbdc.journeys.india-bridge`) centralizes kill switch, staged rollout percentage, FX rate/TTL, mTLS validation, and per-endpoint SQL query/latency budgets (`maxQueriesPerSettle`, `maxLatencyMs`).

## Consequences

- Zero cross-family dependencies (`LEND`, `OPF`, `EVPNC`, `DEN`, `MSF` untouched).
- All existing CBDC MVP-1..MVP-5 regression suites (`CB-J1..J4`, `ELMS-101`, `ELMS-143`, `.eval.sha256`) remain intact and green.
