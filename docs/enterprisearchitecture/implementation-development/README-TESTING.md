# Build And Testing Guide

Current as of: 2026-08-03

## Prerequisites

- JDK 25
- Repository Gradle wrapper 9.6.1
- Docker-compatible runtime for Testcontainers and local infrastructure
- Node.js for governance validators

Use the repository wrapper; do not depend on a machine-global Gradle version.

## Fast Validation

```bash
./gradlew test
npm --prefix tools/validation-node test
npm --prefix tools/validation-node run topology:validate
node tools/validation-node/src/bin/documentation-audit.mjs --strict
```

## Test Layers

| Layer | Purpose | Infrastructure |
|---|---|---|
| Domain unit | Aggregates, value objects and policies | None |
| Application use case | Port orchestration and transaction behavior | Fakes/mocks |
| Adapter integration | JPA, Redis, Kafka, HTTP adapters | Testcontainers or test profile |
| Contract | OpenAPI, AsyncAPI and event compatibility | Contract tooling |
| Architecture | DDD/hexagonal dependency direction | ArchUnit and repository validators |
| Security | Authentication, authorization, dependency and secret controls | Security test suites/scanners |
| Failure/recovery | Outbox, CDC, retry, DLT, duplicate and rollback behavior | PostgreSQL/Kafka/Connect containers |
| Performance | Critical latency/throughput and capacity assumptions | k6/Gatling/JMH as applicable |

## Gradle Gates

```bash
./gradlew clean test
./gradlew archTest architectureTest
./gradlew checkstyleMain checkstyleTest pmdMain pmdTest
./gradlew jacocoTestReport jacocoTestCoverageVerification
```

Task availability differs across modules. Inspect `./gradlew tasks` before treating a missing optional task as a product failure.

## Open Finance Reliability Tests

Tests for an event path must prove:

1. Aggregate and outbox commit or roll back together.
2. Kafka unavailability does not break the local database mutation path.
3. Connector restart and offset/slot recovery do not silently lose committed events.
4. Duplicate delivery and concurrent inbox races produce one business effect.
5. Malformed payloads and missing classification fail closed before Kafka.
6. Retry and DLT routing is bounded, observable and replayable.
7. Trace, event, correlation, causation, tenant and idempotency identity survives the asynchronous path.

## Coverage Policy

Changed business code targets at least 85 percent line and branch coverage. Coverage is one gate among architecture, behavior, security and failure evidence; it is not a substitute for those controls. Generated code and configuration-only modules require an explicit, reviewed exclusion rationale.

## Test Data And Secrets

- Use synthetic or irreversibly anonymized data.
- Never place production PII, credentials, tokens or certificates in fixtures.
- Inject test secrets through environment/test-container configuration.
- Assert that logs, DLT metadata and test reports do not expose raw PII.

## Local Infrastructure

Compatibility profile:

```bash
docker compose up -d postgres redis zookeeper kafka kafka-connect
```

Open Finance Kafka/KRaft profile:

```bash
docker compose -f docker-compose.open-finance-eventing.yml up -d
```

Compose success is local integration evidence only. Kubernetes/OpenShift readiness requires the controls in the [deployment HLD](../../operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md).

## Evidence Required For Completion

- Exact command and revision.
- Test and coverage reports.
- Contract/security scan results.
- Failure-mode evidence for asynchronous paths.
- Environment and dependency versions.
- Known exclusions and residual risk.
- Named reviewer/approver where a governance or production gate is involved.

See the [TDD guide](TDD_IMPLEMENTATION_GUIDE.md), [testing strategy](COMPREHENSIVE_TESTING_STRATEGY.md) and [current project status](../project-management/PROJECT_STATUS.md).
