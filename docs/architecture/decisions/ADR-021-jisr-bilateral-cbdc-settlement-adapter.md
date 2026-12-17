# ADR-021: Jisr Bilateral Cross-Border CBDC Settlement Adapter (DD-17)

## Status
Accepted (2026-12-17, ELMS-61; Gate A conditions a–i resolved during Construction)

## Context
CBUAE's Jisr platform settles cross-border Digital Dirham obligations via direct bilateral central-bank connectivity (in scope: 2 corridors — `UAE-CN` CBUAE–PBOC and `UAE-AZ` CBUAE–CBAR), complementing multilateral `CB-09` mBridge PvP.
ELMS-61 requires atomic recording of both settlement legs (`SOURCE_DEBIT`, `TARGET_CREDIT`), sanctions screening before debit/settlement with human-in-the-loop (HITL) holds, strict `Idempotency-Key` replay safety, Twelve-Factor single-loader configuration, bounded O(1) SQL I/O budgets, and feature-flagged staged rollout with automatic rollback inside the Digital Currency family (`amanahfi-platform/cbdc-journeys`).

## Explicit Out-of-Scope (Condition b)
- Live production CBUAE / PBOC / CBAR Jisr mTLS credentials and production corridor onboarding (`dryRun=true` adapter only until Gate B / credentials).
- Live external CBUAE / FIU sanctions database integration (port abstraction + dry-run watchlist only in `ELMS-61`).
- Backlog `[DDH]` cards `ELMS-62` through `ELMS-71` (each remains blocked pending its own AIDLC Inception + Gate A).
- Modifications to multilateral mBridge consensus/quote flows (`CB-09`), UI/dashboard changes, or non-CBDC product families.

## Decision

### 1. Hexagonal Port & Bounded Service Structure
- Introduce `CbdcJisrCorridorGateway` (corridor validation, bilateral FX bps quote, bilateral settlement execution) backed by `DryRunJisrCorridorAdapter` (`CBDC_JOURNEYS_JISR_DRY_RUN=true` default). When `dryRun=false` without live corridor endpoint/mTLS config, calls fail closed with HTTP `503 jisr_corridor_unavailable`.
- Introduce dedicated `CbdcJisrSettlementService` (avoiding further growth of `CbdcJourneyService`) reusing existing wallet locking, ledger, audit, transactional outbox, and idempotency persistence in one database transaction.

### 2. Sanctions-Screening Source & Jisr Message Standard (Condition h)
- **Sanctions Port:** Abstract compliance screening behind dedicated port `CbdcJisrSanctionsPort`, with `DryRunJisrSanctionsAdapter` evaluating counterparty codes/wallet refs against `CBDC_JOURNEYS_JISR_SANCTIONED_PARTICIPANTS` (deterministic dry-run watchlist) before any debit or corridor call.
- **Bilateral Message Mapping:** Internal adapter maps settlements to canonical ISO 20022 `pacs.008` / `pacs.009` bilateral transfer instructions and `pacs.002` receipt metadata inside signed/mTLS JSON envelopes.
- **Open Assumptions:**
  1. Live CBUAE / FIU sanctions screening API contract and SLA remain an open assumption until Gate B / sandbox credentials; `CbdcJisrSanctionsPort` isolates the domain from that upstream schema.
  2. Exact live CBUAE Jisr wire schema version (`pacs.008` field extensions vs custom JSON-LD/ISO wrapper) remains an open assumption until bilateral sandbox specification; `CbdcJisrCorridorGateway` isolates the adapter boundary.

### 3. Separation of Duties & Unified OAuth/RBAC Authorities (Conditions a, c)
- **Settlement Initiation (`POST /api/v1/cbdc/digital-dirham/jisr/settlements`):** `hasRole('cbdc-operator') and hasAuthority('SCOPE_cbdc:jisr.settle')` (stateless JWT Bearer + DPoP proof, echoing required `X-FAPI-Interaction-ID`); `ROLE_wallet-owner` (even holding retail `SCOPE_cbdc:journey.execute`) is denied `403 forbidden`.
- **HITL Compliance Review (`POST /api/v1/cbdc/digital-dirham/jisr/settlements/{settlementId}/review`):** `hasRole('cbdc-compliance-officer')` (`ROLE_cbdc-compliance-officer` added to `CbdcRoles`) **exclusively**, plus dual-role maker-checker SoD rejecting (`403 forbidden`) if `initiated_by == complianceOfficerSubject`. Neither `ROLE_cbdc-operator` nor `ROLE_wallet-owner` nor the initiating subject may approve or reject a sanctions/HITL hold.
- **Corridor Listing (`GET /api/v1/cbdc/digital-dirham/jisr/settlements`):** `hasAuthority('SCOPE_cbdc:jisr.read') and hasAnyRole('cbdc-operator', 'cbdc-compliance-officer')` (denying retail `wallet-owner` cross-wallet corridor enumeration).
- **Mandate Check Clarification (Condition f):** Removes the undefined "CB-J4 mandate" precondition; initiation validates active wallet status (`!frozen`), sufficient AED balance, corridor support (`UAE-CN`, `UAE-AZ`), and HITL amount/sanctions policy directly.

### 4. Single Validated Config Loader & Feature Flag (Condition f)
- `CbdcJisrProperties` (`@ConfigurationProperties("amanahfi.cbdc.journeys.jisr")`, `@Validated`) binds exclusively from environment variables:
  - `enabled` (`CBDC_JOURNEYS_JISR_ENABLED`, default `false` in app YAML / kill switch returning `503 jisr_feature_disabled` when off)
  - `dryRun` (`CBDC_JOURNEYS_JISR_DRY_RUN`, default `true`)
  - `hitlAmountThresholdMinor` (`CBDC_JOURNEYS_JISR_HITL_AMOUNT_THRESHOLD_MINOR`, `@Positive`, default `1000000L` = `10,000.00 AED` in fils)
  - `corridorBaseUrl`, `connectTimeoutMs`, `readTimeoutMs`, `mtlsEnabled`, `sanctionedParticipants`
- Application startup fails closed via `@AssertTrue` Bean Validation (`isLiveCorridorConfigValid()`) on invalid/non-positive config or live mode (`dryRun=false`) missing `HTTPS` base URL / `mtlsEnabled=true`.
- Production rollout runs gated behind `enabled` (`1% -> 10% -> 100%` applied only on new `settle()` initiation so held `review()` and `listByCorridor()` never fail with `503` mid-rollout) with automatic rollback on error-rate breach or `p95 > 10%` latency regression.

### 5. Canonical Data, SQL I/O Budget & Nightly Scale Target (Conditions d, e)
- Flyway `V8__cbdc_jisr_bilateral_settlement.sql` (on `master`; renumbered sequentially if stacked atop later migrations) creates `cbdc_jisr_settlements` (with `initiated_by` and `(corridor_id, created_at DESC, settlement_id DESC)` keyset index) and `cbdc_jisr_bilateral_legs` with `UNIQUE (corridor_id, idempotency_key)` and `UNIQUE (settlement_id, leg_side)` (`SOURCE_DEBIT` backed by `cbdc_ledger_entries` `JISR_BILATERAL_DEBIT`, `TARGET_CREDIT` mapped to remote counterparty leg ref), plus canonical `req_hash` comparison returning `200` (`idempotentReplay=true`) on identical replay and `409 idempotency_conflict` on payload mismatch.
- **Unified SQL I/O Budget (Condition d):** `<= 9` Hibernate prepared statements (`Statistics.getPrepareStatementCount() <= 9`: idempotency lookup, wallet `FOR UPDATE`, insert settlement, persist `JISR_BILATERAL_DEBIT` ledger entry + `DD_17` `CbdcAuditDecision` + `CbdcOutboxEvent`, update wallet, plus 1 JDBC batch for 2 bilateral legs) and `<= 2` queries per keyset-paginated read (`limit <= 100`). Zero `N+1`, zero filesystem scans.
- **Aligned Nightly Scale Target (Condition e):** `100k` settlements + `200k` bilateral legs across the **2 corridors in scope (`UAE-CN`, `UAE-AZ`)**, asserting `< 20ms` p95 cursor read latency and `< 10%` p95 regression.

## Consequences
- Clean hexagonal isolation behind `CbdcJisrCorridorGateway` and `CbdcJisrSanctionsPort` supports swapping dry-run adapters for live mTLS/sanctions feeds without touching domain rules.
- Separation of duties prevents any operator from self-releasing sanctions/HITL holds.
- Feature-flagged kill switch allows safe pre-Gate-B validation and staged 1%/10%/100% production rollout.
