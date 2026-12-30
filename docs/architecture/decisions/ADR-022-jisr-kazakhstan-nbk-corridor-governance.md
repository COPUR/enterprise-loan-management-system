# ADR-022: Jisr Kazakhstan Corridor (NBK Lead Participant) Multi-CBDC Settlement & Governance Readiness (ELMS-101)

## Status
Accepted (2026-12-30, ELMS-101; upcoming corridor capability gated behind fail-closed governance readiness & feature flag)

## Context
On 22 December 2026, the Central Bank of the UAE (CBUAE) and the National Bank of Kazakhstan (NBK) signed an agreement for NBK to join the Jisr multi-CBDC platform as a lead participant, building on their April 2025 CBDC MoU (Emirates News Agency WAM, 22 Dec 2026). Under Jisr's unified multi-lead governance framework, NBK-onboarded commercial banks in Kazakhstan will settle cross-border CBDC obligations directly with UAE Licensed Financial Institutions (LFIs) in `AED -> KZT` (Digital Dirham fils to Digital Tenge tiyn).

Because the CBUAE–NBK agreement is newly signed (`upcoming` status) and no public technical API specification or final multi-lead governance rules have been published yet, our platform must:
1. Deliver the BIAN-compliant `Payment Execution` Control Record, multi-lead governance state machine, off-bridge compliance/HITL controls, and Twelve-Factor configuration in `amanahfi-platform/cbdc-journeys` without colliding with open `DD-17` (`ELMS-61`, PR `#204`) bilateral `UAE-CN`/`UAE-AZ` artifacts.
2. Fail closed (`HTTP 503 jisr_kz_governance_spec_pending` / `jisr_kz_feature_disabled` / `jisr_kz_corridor_unavailable`) whenever the NBK technical specification is unratified (`AGREEMENT_SIGNED_SPEC_PENDING`, the default) or live mTLS credentials are absent (`dryRun=false`).

## Decision

### 1. BIAN Service Domain & Explicit Control Record State Machine
- **BIAN Service Domain**: `Payment Execution` (`amanahfi-platform/cbdc-journeys`, isolated package `com.amanahfi.cbdc.journeys.jisrkz`).
- **Control Record**: `CbdcJisrKazakhstanSettlement` (`cbdc_jisr_kz_settlements`, Flyway `V9__cbdc_jisr_kazakhstan_nbk_corridor.sql`), storing `(corridor_id, idempotency_key)` uniqueness and `@Version` optimistic locking.
- **Explicit States (`CbdcJisrKazakhstanControlState`)**: `INITIATED`, `BOOKED`, `SETTLED`, `REVERSED`.
  - Allowed transitions: `INITIATED -> BOOKED`, `INITIATED -> REVERSED` (compliance rejection), `BOOKED -> SETTLED`, `BOOKED -> REVERSED` (gateway failure saga compensation), `SETTLED -> REVERSED`.
  - Illegal jumps (such as `INITIATED -> SETTLED`) throw checked `CbdcJisrKazakhstanBusinessException` (`rollbackFor = CbdcJisrKazakhstanBusinessException.class`).
- **Separate Committed Local Transactions (`CbdcJisrKazakhstanTransactionalSteps`)**:
  1. `createInitiatedControlRecord` (`READ_COMMITTED`): validates active source wallet and commits `INITIATED` (writing `cbdc.jisr.kz.held.v1` outbox event if held for sanctions/threshold review).
  2. `bookSettlement` (`READ_COMMITTED` + `PESSIMISTIC_WRITE` on `CbdcLedgerWallet`): debits AED wallet, records `JISR_KZ_DEBIT` ledger entry, and commits `BOOKED`.
  3. Off-transaction gateway dispatch (`CbdcJisrKazakhstanGatewayPort`): executes **outside** any database transaction so no locks or connections are held across network I/O.
  4. `markSettled` (`READ_COMMITTED`): commits `SETTLED` and writes CloudEvents `CbdcJisrKazakhstanSettlementSettledEvent` (`cbdc.jisr.kz.settled.v1`) to `cbdc_journey_outbox` atomically.
  5. `compensateOrRejectToReversed` (`READ_COMMITTED`): idempotent compensating transaction refunding AED (`JISR_KZ_REVERSAL_CREDIT`) if `BOOKED`/`SETTLED` and emitting `cbdc.jisr.kz.reversed.v1`.
- **Independent Audit Trail (`CbdcJisrKazakhstanAuditWriter`)**: `@Transactional(propagation = Propagation.REQUIRES_NEW)` persists `JISR_KZ` `CbdcAuditDecision` entries (`INITIATED`, `BOOKED`, `SETTLED`, `REVERSED`, `DENIED`) that survive rolled-back business rejections.

### 2. Multi-Lead Governance Readiness & Upcoming Spec Guard (`CbdcJisrLeadGovernanceStatus`)
- Models the four lifecycle states of NBK's Jisr lead-participant onboarding:
  - `AGREEMENT_SIGNED_SPEC_PENDING` (**default** in `application.yml`): rejects settlements fail-closed with `503 jisr_kz_governance_spec_pending` and zero wallet movement.
  - `SANDBOX_RATIFIED_ACTIVE`: permits dry-run (`dryRun=true`) pilot verification against NBK-onboarded commercial banks (`KZ-HALYK-01`, `KZ-KASPI-01`, `KZ-FORTE-01`).
  - `PRODUCTION_LIVE_APPROVED`: permits live execution once HTTPS + mTLS transport is provisioned (`@AssertTrue isLiveTransportConfigValid()`).
  - `SUSPENDED_CIRCUIT_BREAKER`: emergency monetary-sovereignty circuit breaker (`503 jisr_kz_corridor_suspended`).

### 3. Security, Separation of Duties, and Twelve-Factor Config
- **Initiation (`POST /api/v1/cbdc/digital-dirham/jisr-kz/settlements`)**: requires `ROLE_cbdc-operator` + `SCOPE_cbdc:jisr.kz.settle`, `Idempotency-Key`, and `X-FAPI-Interaction-ID`.
- **Maker-Checker HITL Review (`POST /api/v1/cbdc/digital-dirham/jisr-kz/settlements/{settlementId}/review`)**: requires `ROLE_cbdc-compliance-officer` exclusively (`cbdc-compliance-officer` added to `CbdcRoles` known-role allow-list) and rejects self-approval (`initiatedBy == complianceOfficerSubject` -> `403 forbidden`).
- **Read & Keyset Pagination (`GET /api/v1/cbdc/digital-dirham/jisr-kz/corridor`, `GET .../settlements`)**: `@Transactional(readOnly = true)`, bounded `limit <= 100` keyset cursor pagination (`idx_cbdc_jisr_kz_corridor_cursor`), zero `N+1`, zero filesystem scans.
- **Single Validated Config Loader (`CbdcJisrKazakhstanProperties`)**: bound from `CBDC_JOURNEYS_JISR_KZ_*` environment variables with kill switch (`enabled=false` default) and `rolloutPercent` (`0..100`).

## Consequences
- Enables full end-to-end automated testing and sandbox readiness for the UAE–Kazakhstan NBK Jisr corridor today while guaranteeing fail-closed protection in default/upcoming deployments until CBUAE & NBK publish the live corridor specification and Gate B approves production credentials.
