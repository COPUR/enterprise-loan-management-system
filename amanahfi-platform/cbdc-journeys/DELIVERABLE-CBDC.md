# DELIVERABLE — CBDC (Digital Dirham `CB-J1..J4` MVP)

**Card:** `ELMS-35` (Journey EPIC) / `ELMS-44` (`CB-J1..J4` E2E Acceptance Suite)  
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

## 2. TDD RED -> GREEN Verification Evidence

- **TDD RED (`:amanahfi-platform:cbdc-journeys:cbdcJourneyAcceptance` before production wiring):**
  - `3 tests completed, 3 failed` (`AssertionFailedError at CbJ1CitizenWalletQrJourneySteps.java:75` — `/actuator/health` unexposed/unpermitted).
- **Embedded Full Module Check (`./gradlew --no-daemon --no-build-cache --no-configuration-cache :amanahfi-platform:cbdc-journeys:clean :amanahfi-platform:cbdc-journeys:check :amanahfi-platform:cbdc-journeys:bootJar`):**
  - **Result:** `BUILD SUCCESSFUL` (`8/8` tests passed: `3/3` Cucumber `CbJ1JourneyAcceptanceTest` + `2/2` `CbdcJourneysContractsAndUnitTest` + `3/3` `CbdcJourneysIntegrationTest`; `0` failed, `0` skipped).
  - **JaCoCo (`0.8.14`, `>= 85%` LINE gate):** `LINE 88.32% (1285/1455)`, `INSTRUCTION 86.72% (6460/7449)`, `BRANCH 56.19% (254/452)`, `METHOD 93.38% (254/272)`, `CLASS 100.00% (53/53)`.
- **Live Docker Compose Smoke Run (`amanahfi-platform/cbdc-journeys/scripts/run-live-cb-j1-smoke.sh`):**
  - **Containers (`cbdc-mvp`):** `cbdc-mvp-cbdc-journeys-1` healthy (`284MiB / 512MiB`), `cbdc-mvp-postgres-1` healthy (`41.7MiB / 256MiB`).
  - **Live Acceptance (`CBDC_BASE_URL=http://127.0.0.1:18085`):** `3/3` scenarios PASSED (`0` failed, `0` skipped) over live HTTP with ephemeral RS256 JWT + ES256 DPoP proofs.

---

## 3. Twelve-Factor App Compliance Table

| Factor | Status | Evidence |
|---|---|---|
| I. Codebase | PASS | Single codebase in `amanahfi-platform/cbdc-journeys`; identical `cbdc-journeys-1.0.0-SNAPSHOT.jar` across embedded/Compose/CI. |
| II. Dependencies | PASS | Gradle dependencies in `amanahfi-platform/cbdc-journeys/build.gradle`; base images pinned by digest (`eclipse-temurin:26.0.2.1_1-jre-alpine-3.24@sha256:158186ab168dc35e5a8e799f6195eef61d57a86a73348fc3a1188317fc40f01c`, `postgres:17.11-alpine@sha256:e5d2edd28b1f8d40a0a6c0c9cdc545b19b56a0d5d88f94bc11a97d970d4700d0`). |
| III. Config | PASS | All environment-varying config (`PORT`, `CBDC_JOURNEYS_DATASOURCE_*`, `CBDC_JOURNEYS_JWT_ISSUER`, `CBDC_JOURNEYS_JWT_AUDIENCE`, `SPRING_APPLICATION_JSON` JWKS SPKI, `CBDC_JOURNEYS_KAFKA_BOOTSTRAP_SERVERS`) injected via env vars (`src/main/resources/application.yml`, `docker-compose.cbdc-mvp.yml`); H2 defaults isolated to `src/test/resources/application.yml`. |
| IV. Backing services | PASS | PostgreSQL and Kafka attached via env-configured coordinates (`CBDC_JOURNEYS_DATASOURCE_URL`, `CBDC_JOURNEYS_KAFKA_BOOTSTRAP_SERVERS`). |
| V. Build, release, run | PASS | Host `bootJar` packaged into immutable non-root container (`COPY --chown=10001:10001 ${JAR_FILE} /app/app.jar`), launched via `ENTRYPOINT ["java", "-jar", "/app/app.jar"]`. |
| VI. Processes | PASS | Stateless REST service (`SessionCreationPolicy.STATELESS` in `CbdcJourneysSecurityConfig.java`), persisted state in PostgreSQL. |
| VII. Port binding | PASS | Binds `0.0.0.0:${PORT:8080}` with `server.forward-headers-strategy: framework`; Compose binds loopback `127.0.0.1:${CBDC_PORT:-18085}:${PORT:-8080}`. |
| VIII. Concurrency | PASS | Stateless HTTP workers, `@Version` optimistic + `@Lock(LockModeType.PESSIMISTIC_WRITE)` DB locking, explicit outbox relay (`auto-startup: false`). |
| IX. Disposability | PASS | Exec-form `ENTRYPOINT`, `server.shutdown: graceful` (`20s` drain), Postgres volume persistence. |
| X. Dev/prod parity | PASS | Compose runs `postgres:17.11-alpine` with PostgreSQL JDBC driver (`org.postgresql:postgresql` runtimeOnly; `com.h2database:h2` testRuntimeOnly). |
| XI. Logs | PASS | Stdout/stderr console logging only; W3C `traceparent` + `X-FAPI-Interaction-ID` propagated. |
| XII. Admin processes | N-A | Schema lifecycle uses JPA `ddl-auto` (`CBDC_JOURNEYS_JPA_DDL_AUTO`) for MVP; any future migration job runs as a one-off container from the same image. |
