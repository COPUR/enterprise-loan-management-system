# ELMS-118 — RULE-GATE-04 Feature-Adoption Gate & Release-Notes Diff

- **Card**: `ELMS-118` (Dispatch 11 — Enterprise ELMS Dependency Modernization & Catalog Convergence)
- **Repository**: `COPUR/enterprise-loan-management-system` | **Java**: 25 LTS
- **UseCaseId**: `UC-ELMS-02` | **FeatureSetId**: `ELMS-FS-DEP-01` | **FeatureId**: `ELMS-F-DEP-05`
- **Gherkin**: `docs/features/lend/adm/17_enterprise_elms_dependency_upgrades.feature`
- **Locked Test**: `tools/validation-node/test/elms-118-dep-upgrades-locked.test.mjs` (`chmod 444`, SHA-256 `c4e395a9e8a8c5a97d5e3c80477cd416138ef43e0923bb912399ca5e49fe5f20`)
- **Parked Scope**: `ELMS-99` left untouched.

## Version Changes, Release-Notes Diff & Adoption Decision (`RULE-GATE-04`)

| Library | From | To | Key Release-Notes Diff | Adoption / No-Adoption Record |
| --- | --- | --- | --- | --- |
| `org.springframework.boot` | `4.1.0` / `4.2.0` | `4.2.1` | Patch release on Spring Boot 4.2 line; security & bug fixes across Spring Framework 7.1.x. | **No-adoption**: Patch convergence across catalog and subprojects; no new Boot features required. |
| `org.springframework.cloud` | `2025.1.2` | `2025.1.6` | Service release aligned with Spring Boot 4.2.1; Gateway & Resilience fixes. | **No-adoption**: Existing Gateway routes & circuit breakers preserved. |
| `org.apache.kafka:kafka-clients` | `4.3.1` | `4.4.0` | Kafka 4.4 client security & protocol maintenance. | **No-adoption**: Existing Kafka producer/consumer contracts preserved. |
| `org.springframework.kafka:spring-kafka` | `4.2.0` | `4.2.1` | Patch release aligned with Kafka 4.4.0 and Spring Boot 4.2.1. | **No-adoption**: Existing listener/outbox patterns preserved. |
| `org.flywaydb:flyway-*` | `12.4.0` | `13.15.0` | PostgreSQL 17/18 compatibility & migration engine updates. | **No-adoption**: Existing SQL migrations preserved without schema syntax changes. |
| `org.springdoc:springdoc-openapi-*` | `3.x` | `3.3.1` | Spring Boot 4.2 OpenAPI 3.1 alignment. | **No-adoption**: Existing OpenAPI annotations preserved. |
| `com.fasterxml.jackson.core:jackson-*` | `2.23.0` | `2.23.1` | Patch security & stability release (Dependabot line). | **No-adoption**: Drop-in patch; existing serialization preserved. |
| `com.google.guava:guava` | `33.7.1-jre` | `33.8.0-jre` | Minor maintenance release (Dependabot line). | **No-adoption**: Drop-in upgrade. |
| `io.rest-assured:rest-assured` | `6.3.0` | `7.0.0` | Jakarta/Java 25 test client alignment (Dependabot line). | **No-adoption**: Existing test assertions preserved. |
| `org.projectlombok:lombok` | `1.18.x` | `1.18.48` | Java 25 LTS javac AST compatibility (Dependabot line). | **No-adoption**: Existing annotations preserved. |
| `io.cucumber:cucumber-bom` | `7.x` / `8.0.x` | `8.1.0` | JUnit Platform 6 / Java 25 alignment (Dependabot line). | **No-adoption**: Existing BDD suites preserved. |
| `net.corda:corda-core` | `4.14.x` | `4.14.5` | Security patch release in `amanahfi-platform` (Dependabot line). | **No-adoption**: Existing Corda integration preserved. |
| `Gradle Wrapper` | `9.9.2` | `9.9.4` | Java 25 LTS & configuration cache fixes (root + `amanahfi-platform`). | **Adopted**: Updated both `gradle-wrapper.properties` to `gradle-9.9.4`. |

## CI Note — CodeQL Exit 32 OOM
CodeQL `Analyze (java-kotlin, none)` exit 32 on `master` is caused by `[ODASA Javac] Non-zero exit code 137` (Linux OOM killer) when `--ram=4096` runs inside the 3g ARM64 self-hosted runner container; workflow files are not modified here (owned by `owner` / runner ops).

## ELMS-127 Follow-Up (PR #209 Sequenced After ELMS-122 PR #210)
- **Branch Sequencing**: Merged `origin/chore/elms-122-hygiene-contracts-readme` (`9993a33b`, PR #210 not yet merged into `master`) into `feat/elms-118-ent-elms-dep-upgrades` (no force-push; `ELMS-99` untouched).
- **Module Convergence**: Converged all 23 remaining `4.1.0` / `4.2.0` Spring Boot declarations (`loan-context`, `payment-context`, `customer-context`, `buildSrc`, `amanahfi-platform/settings.gradle`, `services/openfinance-*`, `open-finance-context/*`, `shared-infrastructure`, `masrufi-framework`, `gradle/builds/*`, `templates/microservice`, `test-plugin-compatibility`) to **`4.2.1`** (`0` remaining `4.1.0`/`4.2.0`).
- **Springdoc**: Upgraded `springdoc-openapi` (`3.2.1 -> 3.3.1`) and `springdoc-openapi-starter-webmvc-ui` (`3.0.3 -> 3.3.1`) in `gradle/libs.versions.toml`.
- **Strengthened Locked Test** (`tools/validation-node/test/elms-118-dep-upgrades-locked.test.mjs`, `chmod 444`, 0 weakening):
  - Old SHA-256: `c4e395a9e8a8c5a97d5e3c80477cd416138ef43e0923bb912399ca5e49fe5f20`
  - New SHA-256: `e4491cb3e8bc5eb29345c2c02232c91c28565fd67546d63011855814e9ded5ae`
- **Multi-Module Verification & Coverage (Java 25 LTS, Gradle 9.9.4, Spring Boot 4.2.1)**:
  - `amanahfi-platform/api-gateway`: `87.79%` (`992/1130`)
  - `amanahfi-platform/cbdc-journeys`: `91.36%` (`2665/2917`)
  - `shared-kernel`: `check` PASS
  - **Bundle-wide**: `90.36%` (`3657/4047` >= `85%`)

## ELMS-136 Follow-Up (Springdoc 3.3.1 Convergence & `payment-infrastructure` `-Werror`)
- **Springdoc Resolved `3.3.1`**: Replaced stale `3.2.1`/`3.0.3` pins across `shared-infrastructure/build.gradle`, `payment-context/payment-infrastructure/build.gradle`, `masrufi-framework/build.gradle`, `open-finance-context/open-finance-infrastructure/build.gradle`, `gradle/builds/build-native.gradle`, and `gradle/builds/build-simple.gradle`.
- **`payment-infrastructure` `-Werror`**: Resolved Spring Boot 4.2.1 `RestTemplate` / `RestTemplateBuilder` removal warnings in `MLModelService`, `ExternalFraudDetectionClient`, and `FraudDetectionConfiguration`.
- **Locked Test** (`tools/validation-node/test/elms-118-dep-upgrades-locked.test.mjs`, `chmod 444`):
  - Old SHA-256: `e4491cb3e8bc5eb29345c2c02232c91c28565fd67546d63011855814e9ded5ae`
  - New SHA-256: `cae936bee49d66b97dec494cecaedf86d1bd10e3b9ea33100e0a83e9991af876`
