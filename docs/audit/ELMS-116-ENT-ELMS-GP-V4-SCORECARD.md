# ELMS-116 — Enterprise ELMS Golden Principles v4.0 Conformance Audit Scorecard

- **Card**: `ELMS-116` (Dispatch 9 — Read-Only Audit)
- **Repository**: `COPUR/enterprise-loan-management-system` | **Baseline `master` SHA**: `2f2eb2db`
- **UseCaseId**: `UC-ELMS-05` | **FeatureSetId**: `ELMS-FS-GP-01` | **FeatureId**: `ELMS-F-GP-08`
- **Gherkin**: `docs/features/lend/adm/15_enterprise_elms_gp_audit.feature`
- **WorkflowIdPattern**: `/lend/enterprise-elms-gp/golden-principles-conformance/mvp-1/ent-elms-gp-audit/v01/audit-scorecard`
- **Scope Guard**: Read-only audit; parked `ELMS-99` scope and all 47 open PRs left untouched.
- **Gate Status**: **RED** (open `BLOCKER` findings present).

## 1. Executive Summary & Severity Counts

| Severity | Count | Summary |
| --- | ---: | --- |
| **BLOCKER** | 2 | `RULE-DB-02` floating-point `Double` for Zakat amount; `GP-34` master CI red on Trivy / 165 security alerts |
| **CRITICAL** | 4 | `GP-12` unpinned mutable Dockerfile tags & missing non-root `USER`; `GP-35` CodeQL exit 32 OOM (SIGKILL 137); `RULE-DB-02` `double` rate aggregation; `RULE-DB-13` implicit `open-in-view` |
| **STANDARD** | 2 | `GP-18` legacy/duplicate root folders (tracked for `ST-017`); `GP-12` mutable Debezium image tag |
| **TOTAL** | **8** | Grouped into Fix Areas 1..4 (separated from Dispatch 11) |

## 2. Detailed Findings Scorecard (`[SEVERITY][RULE-ID] file:line`)

### Fix Area 1 — Monetary Precision & JPA Session Hygiene
- `[BLOCKER][RULE-DB-02]` `amanahfi-platform/src/main/java/com/amanahfi/platform/regulatory/infrastructure/adapter/HsaApiAdapter.java:242` — `extractZakatAmount` returns floating-point `Double` for monetary amount instead of `BigDecimal`.
- `[CRITICAL][RULE-DB-02]` `open-finance-context/open-finance-infrastructure/src/main/java/com/enterprise/openfinance/infrastructure/adapter/input/rest/OpenFinanceLoanController.java:567` — `calculateAverageRate` uses `double` instead of `BigDecimal` with explicit `RoundingMode`.
- `[CRITICAL][RULE-DB-13]` `loan-context`, `payment-context`, `customer-context`, `risk-context`, `compliance-context` `application.yml` — `spring.jpa.open-in-view: false` is not explicitly configured.

### Fix Area 2 — Java 25 LTS Dockerfile Digest Pinning & Non-Root `USER`
- `[CRITICAL][GP-12]` `open-finance-context/open-finance-infrastructure/Dockerfile:1`, `amanahfi-platform/Dockerfile:3,29`, `templates/microservice/infrastructure/Dockerfile:1`, and 7 `services/openfinance-*-service/infrastructure/Dockerfile:1` — Mutable base tags (`eclipse-temurin:25-jre`, `bellsoft/liberica-openjre-alpine-musl:25-cds`) without `@sha256:` digest; the 8 `infrastructure/Dockerfile` files also omit non-root `USER`.
- `[STANDARD][GP-12]` `integration-context/kafka-connect-open-finance-smt/Dockerfile:1` — Mutable `quay.io/debezium/connect:3.6.0.Final` tag without `@sha256:` digest (already runs `USER kafka` at line 11).

### Fix Area 3 — Master CI Red Diagnosis (Trivy, 165 Alerts, CodeQL Exit 32 OOM)
- `[BLOCKER][GP-34]` `.github/workflows/ci.yml` (`oss-vulnerability-scan`) — Trivy/dependency vulnerabilities and 165 open security alerts keep `master` CI red; remediation separated into targeted transitive pins vs **Dispatch 11** full dependency modernization.
- `[CRITICAL][GP-35]` `.github/workflows/codeql.yml` (`Analyze (java-kotlin, none)`) — `codeql database finalize` fails with exit code 32 because `[ODASA Javac]` is killed by the Linux OOM killer (`Non-zero exit code 137`) when `--ram=4096` runs on the 3g ARM64 self-hosted runner container, leaving zero extracted Java source files. Owned by `owner` / runner ops (do not weaken scanner).

### Fix Area 4 — Repository Hygiene (ST-017)
- `[STANDARD][GP-18]` `bankwide`, `infra`, `loan-service`, `payment-service`, `simple-test`, `standalone-test`, `tdd-test`, `temp-src` — Pre-existing legacy/duplicate root directories tracked for `ST-017` consolidation.

## 3. Positive Controls Verified on `2f2eb2db`
- **Java 25 LTS**: Root and subproject Gradle toolchains enforce Java 25 LTS (`5806bef3`, ELMS-60).
- **Reference Digest-Pinned Non-Root Container**: `amanahfi-platform/cbdc-journeys/Dockerfile:5,17` pins `eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:...` and `USER 10001:10001`.
- **Schema Safety (`RULE-DB-09`)**: Zero `ddl-auto: update/create` across bounded-context configs.
- **Kafka Deserialization (`GP-14`)**: `open-finance-context/open-finance-infrastructure/src/main/resources/application-open-finance-provider.yml:72` restricts `spring.json.trusted.packages` to `com.enterprise.openfinance.*`.
- **Scope Integrity**: Parked `ELMS-99` scope and all 47 open PRs were not modified.
