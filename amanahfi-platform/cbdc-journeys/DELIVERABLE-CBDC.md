# DELIVERABLE — CBDC (Digital Dirham `CB-J1..J4` MVP)

**Card:** `ELMS-35` (Journey EPIC) / `ELMS-44` (`CB-J1..J4` E2E Acceptance Suite) / `ELMS-49` (`[MVP2-CBDC]` `CB-J2-FUND`) / `ELMS-53` (`[MVP3-CBDC]` `CB-J3-SWEEP`) / `ELMS-56` (`[MVP4-CBDC]` Epic) / `ELMS-57` (`[MVP4-CBDC]` `CB-J4-P2P`)  
**Module:** `amanahfi-platform/cbdc-journeys`  
**Service URL (Local Docker Compose):** `http://127.0.0.1:18085/actuator/health` (`{"groups":["liveness","readiness"],"status":"UP"}`)  
**Compose Project:** `cbdc-mvp` (`amanahfi-platform/cbdc-journeys/docker-compose.cbdc-mvp.yml`)  
**Clean-Shell Independent Rerun Command (from repo root):** `bash amanahfi-platform/cbdc-journeys/scripts/run-live-cb-j1-smoke.sh`  
**CI Runner Dependency:** `PLT-100` (`[self-hosted, copur-free]` migration for `COPUR/enterprise-loan-management-system`)

---

## 1. User-Level Journey Scope (`CB-J1` Citizen Wallet -> Fund -> Merchant QR Pay)

Implemented & verified end-to-end through the real HTTP + FAPI 2.0 RS256 JWT + RFC 9449 ES256 DPoP authentication path (`amanahfi-platform/cbdc-journeys/src/test/resources/features/cbdc_j1_citizen_wallet_qr_journey.feature`):

1. **`@p0 @smoke` — Citizen `TIER_2` KYC wallet onboarding, reverse-waterfall funding, merchant QR payment, balance & audit receipt:**
   - Health check: `GET /actuator/health` -> `200 {"status":"UP"}`.
   - Mandate creation: `POST /api/v1/cbdc/journeys/mandates` (RS256 JWT + ES256 DPoP + `Idempotency-Key` + `X-FAPI-Interaction-ID`) -> `201 ACTIVE`.
   - Wallet onboarding + funding: `POST /api/v1/cbdc/journeys/cb-j1/onboarding-funding` (`TIER_2`, `300,000` AED minor units) -> `200 COMPLETED`, `settledMinor=250000`, `sweptToDepositMinor=50000` (reverse waterfall sweep).
   - Merchant QR payment: `POST /api/v1/cbdc/journeys/cb-j2/pay` (`rail=QR_MERCHANT`, `15,000` AED minor units to `MERCH-CARREFOUR-01`) -> `200 COMPLETED`.
   - Balance & receipt verification: `GET /api/v1/cbdc/journeys/wallets/{walletId}` -> `balanceMinor=235000`, `depositSweptMinor=50000`; `GET /api/v1/cbdc/journeys/audit` -> `APPROVED` receipts with W3C `traceparent` for `CB-J1` and `CB-J2`.
2. **`@p0 @security` — Unauthenticated fail-closed guard:**
   - `GET /api/v1/cbdc/journeys/audit` without JWT/DPoP -> `401` RFC 9457 `application/problem+json`.
3. **`@p0 @limits` — `TIER_2` per-transaction limit enforcement:**
   - `POST /api/v1/cbdc/journeys/cb-j2/pay` (`60,000` > `50,000` `TIER_2` cap) -> `422` RFC 9457 `application/problem+json`, balance unchanged at `250000`.

---

## 1A. MVP-2 User-Level Journey Scope (`CB-J2-FUND` Direct Deposit -> CBDC Wallet 1:1 & Holding-Limit Refusal)

Implemented & verified end-to-end through the real HTTP + FAPI 2.0 RS256 JWT + RFC 9449 ES256 DPoP path (`amanahfi-platform/cbdc-journeys/src/test/resources/features/cbdc_j2_fund_from_deposit_journey.feature`, locked via `.eval.sha256`):

1. **`@p0 @e2e @mvp2 @CB-J2-FUND` — 1:1 deposit-to-wallet funding within configured holding limit & idempotent retry:**
   - Reads configured `TIER_1` limits via `GET /api/v1/cbdc/journeys/config/tier-limits` (ADR-018 Twelve-Factor placeholder limits).
   - Opens empty `TIER_1` wallet, registers linked deposit (`POST /api/v1/cbdc/journeys/deposits`), funds 1:1 (`POST /api/v1/cbdc/journeys/wallets/{walletId}/fund` with `SCOPE_cbdc:wallet.fund`), verifies wallet credited 1:1, deposit debited once (`debitCount = 1`), paired `DEPOSIT_DEBIT` + `CBDC_WALLET_CREDIT` entries (`GET /wallets/{walletId}/ledger`), and `idempotentReplay = true` on `Idempotency-Key` retry.
2. **`@p0 @regression @mvp2 @CB-J2-FUND` — Strict holding-limit refusal with zero movement:**
   - Funding beyond `tiers.TIER_1.maxHoldingMinor` returns `422` RFC 9457 `application/problem+json` (`code = holding_limit_exceeded`), leaving wallet balance, deposit balance, and `debitCount` unchanged.
3. **`@p0 @security @mvp2 @CB-J2-FUND` — Missing fund scope & failed KYC guards:**
   - Funding without `cbdc:wallet.fund` scope returns `403` `forbidden` with zero movement; onboarding when the trusted KYC record (`PUT /api/v1/cbdc/journeys/kyc-records/{subject}` with `SCOPE_cbdc:kyc.write`) is `FAILED` returns `403` `kyc_verification_failed` without creating a wallet.
4. **`@p0 @security @mvp2 @CB-J2-FUND` — Fail-closed trusted KYC guard against untrusted request body `kycStatus`:**
   - Onboarding for a subject with no trusted KYC record or verified JWT `kyc_status` claim returns `403` `kyc_verification_failed` even when the caller sends `kycStatus: "PASSED"` in the request body; no wallet is created.

---

## 1B. MVP-3 User-Level Journey Scope (`CB-J3-SWEEP` Incoming Transfer Holding-Limit Sweep & Audited Compliance Freezes)

Implemented & verified end-to-end through the real HTTP + FAPI 2.0 RS256 JWT + RFC 9449 ES256 DPoP path (`amanahfi-platform/cbdc-journeys/src/test/resources/features/05_cb_j3_sweep_audit.feature`, locked via `.eval.sha256` with `6/6 OK` including inherited `CB-J2-FUND`):

1. **`@p0 @e2e @mvp3 @CB-J3-SWEEP` — Incoming transfer above the holding limit is swept back 1:1:**
   - `TIER_3` wallet (`maxHoldingMinor = 5,000,000` / `50,000.00 AED` configured via env/properties) with `49,500.00 AED` balance receives `1,000.00 AED` (`POST /api/v1/cbdc/journeys/wallets/{walletId}/incoming-transfers`): wallet caps at `50,000.00 AED`, excess `500.00 AED` sweeps 1:1 to linked deposit account, total conserved (`GET /wallets/{walletId}/sweep-ledger` records `INCOMING_TRANSFER_CREDIT`, `SWEEP_WALLET_DEBIT`, `SWEEP_DEPOSIT_CREDIT`, and outbox emits `cbdc.transfer.swept.v1`).
2. **`@p0 @regression @mvp3 @CB-J3-SWEEP` — Replaying the same incoming transfer (`transferId` + `Idempotency-Key`) does not sweep twice:**
   - Replay returns `idempotentReplay = true` with the original `creditedWalletMinor` / `sweptToDepositMinor` and zero second ledger movement.
3. **`@p0 @regression @mvp3 @CB-J3-SWEEP` — Unlinked wallet refuses incoming transfer excess above holding limit:**
   - Unlinked wallet (`linkedDepositAccountId = null`) exceeding holding limit returns `422` RFC 9457 `application/problem+json` (`code = no_linked_deposit_account`), leaving wallet balance unchanged.
4. **`@p1 @regression @mvp3 @CB-J3-SWEEP @UC-CB-12` — Compliance `FREEZE` and `UNFREEZE` decisions are scope-guarded and audited:**
   - `POST /api/v1/cbdc/journeys/wallets/{walletId}/freeze-decisions` (requiring `SCOPE_cbdc:compliance.freeze`) transitions wallet status and writes immutable `cbdc_journey_audits` records (`decision = "FREEZE"` / `"UNFREEZE"`, verified via `GET /api/v1/cbdc/journeys/audit`) plus outbox event `cbdc.wallet.freeze.audited.v1`.

---

## 1C. MVP-4 User-Level Journey Scope (`CB-J4-P2P` P2P Digital Dirham Transfer, Replay Safety & Freeze Enforcement)

Implemented & verified end-to-end through the real HTTP + FAPI 2.0 RS256 JWT + RFC 9449 ES256 DPoP path (`amanahfi-platform/cbdc-journeys/src/test/resources/features/06_cb_j4_p2p_freeze.feature`, locked via `.eval.sha256` with `10/10 OK` across MVP-2..MVP-4):

1. **`@p0 @e2e @mvp4 @CB-J4-P2P` — Wallet-to-wallet Digital Dirham transfer settles 1:1 and emits confirmed domain event:**
   - `POST /api/v1/cbdc/digital-dirham/transfer` (`SCOPE_cbdc:wallet.transfer` + `Idempotency-Key` + `X-FAPI-Interaction-ID`) acquires wallets in lexicographical lock order, debits sender (`P2P_DEBIT`) and credits active target (`P2P_CREDIT`), persists `cbdc_p2p_transfers` (`status = CONFIRMED`), exposes status via `GET /api/v1/cbdc/digital-dirham/transfer/{transferId}/status`, and records `DigitalDirhamTransactionConfirmedEvent` in DB outbox (`cbdc.p2p.confirmed.v1`, queryable via `GET /api/v1/cbdc/journeys/outbox`).
2. **`@p0 @regression @mvp4 @CB-J4-P2P` — Rules & validation enforcement:**
   - Over-balance transfer (`5000.00 > 1000.00`) returns `422` (`insufficient_wallet_balance`), zero amount (`0.00`) is rejected (`400`), and frozen recipient returns `409` (`wallet_frozen`) with zero balance change.
3. **`@p0 @regression @mvp4 @CB-J4-P2P` — Idempotent replay protection:**
   - Repeating the same `transferId` and `Idempotency-Key` returns `200 OK` with `idempotentReplay = true` and moves money zero extra times.
4. **`@p1 @regression @mvp4 @CB-J4-P2P @UC-CB-12` — Freeze & unfreeze lifecycle with audit trail:**
   - `POST /api/v1/cbdc/digital-dirham/wallet/{walletId}/freeze` (`SCOPE_cbdc:compliance.freeze`) blocks outgoing P2P (`409` `wallet_frozen`) and writes immutable `FREEZE` audit (`GET /api/v1/cbdc/journeys/audit`); `POST /api/v1/cbdc/digital-dirham/wallet/{walletId}/unfreeze` restores active P2P capability (`CONFIRMED`).

---

## 2. TDD RED -> GREEN Verification Evidence

- **TDD RED (MVP-1 `CB-J1` before production wiring):**
  - `3 tests completed, 3 failed` (`AssertionFailedError at CbJ1CitizenWalletQrJourneySteps.java:75` — `/actuator/health` unexposed/unpermitted).
- **TDD RED (MVP-2 `CB-J2-FUND` baseline on locked grader v2 + P1 regression tests):**
  - `CbJ2FundJourneyAcceptanceTest`: `4 tests completed, 4 failed` (`0/4` passed before `PUT /kyc-records/{subject}` existed).
  - P1 #1 (`shouldPreventDoubleDebitCreditOnConcurrentSameIdempotencyKeyFundRequests`): failed (`[false, false]` instead of `[false, true]`).
  - P1 #2 (`shouldRejectOnboardingWithBodyKycPassedWhenNoTrustedKycRecordExists`): failed (`200` instead of `403`).
  - P1 #3 (`shouldBaselineAndMigrateExistingDdlAutoUpdateSchemaUsingApplicationConfig`): failed (`FlywayException: Found non-empty schema(s) "PUBLIC" but no schema history table`).
  - Locked grader v2 `.eval.sha256` (`chmod 444`):
    - `0a84b455ed8762a75dac8b11afa5bc43dcd97a997ec6cde49c8a56a1995579b5  src/test/resources/features/cbdc_j2_fund_from_deposit_journey.feature`
    - `ca02382580e11ca1f410de31a050e8ebb80b2595b87fb6025bd6d47a92a935cc  src/test/java/com/amanahfi/cbdc/journeys/acceptance/CbJ2FundJourneyAcceptanceTest.java`
    - `8b928aa96b02fa641b8e74e81ee22d4a53b8d148b3826e95d1afb641700d2790  src/test/java/com/amanahfi/cbdc/journeys/acceptance/CbJ2FundFromDepositJourneySteps.java`
- **Embedded Full Module Check (`./gradlew --no-daemon -Dorg.gradle.jvmargs="-Xmx1280m -Xms256m" :amanahfi-platform:cbdc-journeys:clean :amanahfi-platform:cbdc-journeys:check --console=plain`):**
  - **Result:** `BUILD SUCCESSFUL` (`17/17` tests passed: `3/3` Cucumber `CbJ1JourneyAcceptanceTest` + `4/4` Cucumber `CbJ2FundJourneyAcceptanceTest` + `3/3` `CbdcJourneysContractsAndUnitTest` + `1/1` `CbdcFlywayBaselineUpgradeTest` + `6/6` `CbdcJourneysIntegrationTest`; `0` failed, `0` skipped).
  - **JaCoCo (`0.8.14`, `>= 85%` LINE gate):** `LINE 90.37% (1746/1932)`, `INSTRUCTION 88.63% (8765/9889)`, `BRANCH 58.05% (346/596)`.
  - **Cumulative Regression Manifest:** `amanahfi-platform/cbdc-journeys/regression/MVP-2.manifest`.
- **Live Docker Compose Smoke Run (`bash amanahfi-platform/cbdc-journeys/scripts/run-live-cb-j1-smoke.sh`):**
  - **Containers (`cbdc-mvp`):** `cbdc-mvp-cbdc-journeys-1` healthy (`309.7MiB / 512MiB`), `cbdc-mvp-postgres-1` healthy (`43.67MiB / 256MiB`), Flyway `V1`, `V2` & `V3` `success=t` + Hibernate `ddl-auto=validate`.
  - **Live Acceptance (`CBDC_BASE_URL=http://127.0.0.1:18085`):** `7/7` scenarios PASSED (`CB-J1=3/3`, `CB-J2-FUND=4/4`, `failures=0`, `errors=0`, `skipped=0`) over live HTTP with ephemeral RS256 JWT + ES256 DPoP proofs.
- **TDD RED (MVP-3 `CB-J3-SWEEP` baseline on locked grader):**
  - `CbJ3SweepAuditJourneyAcceptanceTest`: `5 tests completed, 5 failed` (`0/5` passed on baseline before MVP-3 schema/endpoints existed; log: `orders/mvp3-CB-J3-SWEEP-baseline-red.log`).
- **Embedded Cumulative MVP-3 Check (`./gradlew --no-daemon -Dorg.gradle.jvmargs="-Xmx1280m -Xms256m -XX:MaxMetaspaceSize=384m" :amanahfi-platform:cbdc-journeys:clean :amanahfi-platform:cbdc-journeys:check --console=plain`):**
  - **Result:** `BUILD SUCCESSFUL` (`23/23` tests passed: `3/3` `CbJ1JourneyAcceptanceTest` + `4/4` `CbJ2FundJourneyAcceptanceTest` + `5/5` `CbJ3SweepAuditJourneyAcceptanceTest` + `3/3` `CbdcJourneysContractsAndUnitTest` + `1/1` `CbdcFlywayBaselineUpgradeTest` + `7/7` `CbdcJourneysIntegrationTest`; `0` failed, `0` skipped).
  - **JaCoCo (`0.8.14`, `>= 85%` LINE gate):** `LINE 89.95% (2068/2299)`, `INSTRUCTION 88.36% (10557/11948)`, `BRANCH 59.63% (421/706)`, `CLASS 100.00% (89/89)`.
  - **Cumulative Regression Manifest:** `amanahfi-platform/cbdc-journeys/regression/MVP-3.manifest`.
- **Live Docker Compose MVP-3 Smoke Run (`bash amanahfi-platform/cbdc-journeys/scripts/run-live-cb-j1-smoke.sh`):**
  - **Containers (`cbdc-mvp`):** `cbdc-mvp-cbdc-journeys-1` healthy (`296.6MiB / 512MiB`), `cbdc-mvp-postgres-1` healthy (`44.68MiB / 256MiB`), Flyway `V1`–`V4` `success=t` + Hibernate `ddl-auto=validate`.
  - **Live Acceptance (`CBDC_BASE_URL=http://127.0.0.1:18085`):** `12/12` scenarios PASSED (`CB-J1=3/3`, `CB-J2-FUND=4/4`, `CB-J3-SWEEP=5/5`, `failures=0`, `errors=0`, `skipped=0`) over live HTTP with ephemeral RS256 JWT + ES256 DPoP proofs.
- **TDD RED (MVP-4 `CB-J4-P2P` baseline on locked grader):**
  - `CbJ4P2pFreezeJourneyAcceptanceTest`: `7 tests completed, 7 failed` (`0/7` passed on baseline before MVP-4 `V5` schema & `/api/v1/cbdc/digital-dirham/*` endpoints existed; log: `orders/mvp4-CB-J4-P2P-baseline-red.log`).
- **Embedded Cumulative MVP-4 Check (`./gradlew --no-daemon -Dorg.gradle.jvmargs="-Xmx768m -XX:+UseG1GC" :amanahfi-platform:cbdc-journeys:clean :amanahfi-platform:cbdc-journeys:check`):**
  - **Result:** `BUILD SUCCESSFUL` (`31/31` tests passed: `3/3` `CbJ1JourneyAcceptanceTest` + `4/4` `CbJ2FundJourneyAcceptanceTest` + `5/5` `CbJ3SweepAuditJourneyAcceptanceTest` + `7/7` `CbJ4P2pFreezeJourneyAcceptanceTest` + `3/3` `CbdcJourneysContractsAndUnitTest` + `1/1` `CbdcFlywayBaselineUpgradeTest` + `8/8` `CbdcJourneysIntegrationTest`; `0` failed, `0` skipped).
  - **JaCoCo (`0.8.14`, `>= 85%` LINE gate):** `LINE 89.52% (2297/2566)`, `INSTRUCTION 88.15% (11905/13506)`, `BRANCH 59.28% (479/808)`, `CLASS 100.00% (99/99)`.
  - **Cumulative Regression Manifest:** `amanahfi-platform/cbdc-journeys/regression/MVP-4.manifest`.
- **Live Docker Compose MVP-4 Smoke Run (`bash amanahfi-platform/cbdc-journeys/scripts/run-live-cb-j1-smoke.sh`):**
  - **Containers (`cbdc-mvp`):** `cbdc-mvp-cbdc-journeys-1` healthy (`306.5MiB / 512MiB`), `cbdc-mvp-postgres-1` healthy (`42.94MiB / 256MiB`), Flyway `V1`–`V5` `success=t` + Hibernate `ddl-auto=validate`.
  - **Live Acceptance (`CBDC_BASE_URL=http://127.0.0.1:18085`):** `19/19` scenarios PASSED (`CB-J1=3/3`, `CB-J2-FUND=4/4`, `CB-J3-SWEEP=5/5`, `CB-J4-P2P=7/7`, `failures=0`, `errors=0`, `skipped=0`) over live HTTP with ephemeral RS256 JWT + ES256 DPoP proofs.

---

## 3. Twelve-Factor App Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single codebase in `amanahfi-platform/cbdc-journeys`; identical `cbdc-journeys-1.0.0-SNAPSHOT.jar` across embedded/Compose/CI. |
| II. Dependencies | PASS | Gradle dependencies in `amanahfi-platform/cbdc-journeys/build.gradle`; base images pinned by digest (`eclipse-temurin:26.0.2.1_1-jre-alpine-3.24@sha256:158186ab168dc35e5a8e799f6195eef61d57a86a73348fc3a1188317fc40f01c`, `postgres:17.11-alpine@sha256:e5d2edd28b1f8d40a0a6c0c9cdc545b19b56a0d5d88f94bc11a97d970d4700d0`). |
| III. Config | PASS | All environment-varying config (`PORT`, `CBDC_JOURNEYS_DATASOURCE_*`, `CBDC_JOURNEYS_JWT_ISSUER`, `CBDC_JOURNEYS_JWT_AUDIENCE`, `SPRING_APPLICATION_JSON` JWKS SPKI, `CBDC_JOURNEYS_KAFKA_BOOTSTRAP_SERVERS`, `CBDC_JOURNEYS_TIER_3_*`) injected via env vars (`src/main/resources/application.yml`, `docker-compose.cbdc-mvp.yml`); test H2 overrides isolated to integration tests (`@DynamicPropertySource`). |
| IV. Backing services | PASS | PostgreSQL and Kafka attached via env-configured coordinates (`CBDC_JOURNEYS_DATASOURCE_URL`, `CBDC_JOURNEYS_KAFKA_BOOTSTRAP_SERVERS`). |
| V. Build, release, run | PASS | Host `bootJar` packaged into immutable non-root container (`COPY --chown=10001:10001 ${JAR_FILE} /app/app.jar`), launched via `ENTRYPOINT ["java", "-jar", "/app/app.jar"]`. |
| VI. Processes | PASS | Stateless REST service (`SessionCreationPolicy.STATELESS` in `CbdcJourneysSecurityConfig.java`), persisted state in PostgreSQL. |
| VII. Port binding | PASS | Binds `0.0.0.0:${PORT:8080}` with `server.forward-headers-strategy: framework`; Compose binds loopback `127.0.0.1:${CBDC_PORT:-18085}:${PORT:-8080}`. |
| VIII. Concurrency | PASS | Stateless HTTP workers, `@Version` optimistic + `@Lock(LockModeType.PESSIMISTIC_WRITE)` DB locking, explicit outbox relay (`auto-startup: false`). |
| IX. Disposability | PASS | Exec-form `ENTRYPOINT`, `server.shutdown: graceful` (`20s` drain), Postgres volume persistence. |
| X. Dev/prod parity | PASS | Compose runs `postgres:17.11-alpine` with PostgreSQL JDBC driver (`org.postgresql:postgresql` runtimeOnly; `com.h2database:h2` testRuntimeOnly). |
| XI. Logs | PASS | Stdout/stderr console logging only; W3C `traceparent` + `X-FAPI-Interaction-ID` propagated. |
| XII. Admin processes | PASS | Flyway auto-migration (`V1__cbdc_journeys_baseline.sql`, `V2__cbdc_deposit_accounts_and_ledger_entries.sql`, `V3__cbdc_kyc_records.sql`, `V4__cbdc_sweep_audit_and_unlinked_wallets.sql`, `V5__cbdc_p2p_transfers.sql`) with `CBDC_JOURNEYS_FLYWAY_ENABLED=true`, `CBDC_JOURNEYS_FLYWAY_BASELINE_ON_MIGRATE=true` (`baseline-version: 0` for upgrading existing `ddl-auto: update` schemas), and `CBDC_JOURNEYS_JPA_DDL_AUTO=validate`. |
