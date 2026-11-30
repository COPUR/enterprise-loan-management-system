# Component Baseline 2026

Status: Implemented and verified
Effective date: 2026-08-03
Owner: Platform Engineering and Open Finance Architecture

## Decision

The repository uses Java 26 and Spring Boot 4.1 as its application platform.
Spring-managed libraries follow the Spring Boot and Spring Cloud BOMs. Direct
version constraints are retained only for components outside those BOMs or for
runtime compatibility boundaries such as Kafka Connect.

| Area | Governed version | Scope |
|---|---:|---|
| OpenJDK | 26 | Build, test, and application runtime |
| Gradle Wrapper | 9.6.1 | Root build and standalone services |
| Spring Boot | 4.1.0 | Application plugins and dependency BOM |
| Spring Framework | 7.0.8 | Managed by Boot 4.1 |
| Spring Security | 7.1.0 | Managed by Boot 4.1 |
| Spring Data JPA | 4.1.0 | Managed by Boot 4.1 |
| Spring Kafka | 4.1.0 | Managed by Boot 4.1 |
| Spring Cloud | 2025.1.2 | Boot 4.1-compatible release train |
| Spring Cloud Gateway | 5.0.2 | Reactive provider edge gateway |
| Hibernate ORM | 7.4.1.Final | Managed by Boot 4.1 |
| Flyway | 12.4.0 | Core plus PostgreSQL database module |
| PostgreSQL JDBC | 42.7.11 | Managed by Boot 4.1 |
| Jackson | 2.21.4 | Application and isolated Kafka Connect SMT JSON processing |
| Caffeine | 3.2.4 | In-process cache implementation where cache-aside is local |
| Testcontainers | 2.0.5 | New prefixed module coordinates |
| JUnit Platform/Jupiter | 6.0.3 | Test runtime and launcher |
| Springdoc OpenAPI | 3.0.3 | Spring Boot 4 integration |
| Resilience4j | 2.4.0 | `resilience4j-spring-boot4` integration |

## Data and Integration Runtime

| Component | Governed version | Compatibility decision |
|---|---:|---|
| PostgreSQL | 15.18 | Main compatibility environment; major 15 retained by design |
| PostgreSQL | 17.10 | Focused Open Finance eventing environment |
| Redis | 7.4.9 | Cache-aside only; security-patched Redis 7 line |
| Apache Kafka | 4.3.1 | Focused KRaft-based Open Finance eventing environment |
| Confluent Platform | 7.9.8 | Main compatibility compose requiring ZooKeeper |
| Debezium Connect | 3.6.0.Final | CDC worker built against Kafka Connect 4.3 |
| Kafka Connect SMT API | 4.3.1 | Java 21 bytecode for the Debezium worker boundary |
| Keycloak server | 26.7.0 | Local identity provider and FAPI integration baseline |
| Keycloak Java client | 26.0.11 | Current published client-library line |
| NGINX | 1.30 | Current stable reverse-proxy line |

PostgreSQL 15 and Redis 7 are deliberate major-version holds. Patch releases
remain mandatory. Major upgrades require migration, performance, failover,
backup/restore, CDC-offset, and rollback evidence before promotion.

## Upgrade Controls

- Use the Boot and Cloud BOMs; do not pin Spring transitive dependencies in
  bounded-context modules.
- Keep aggregate persistence and outbox insertion in one PostgreSQL transaction.
- Keep Redis outside write transactions and treat cache loss as recoverable.
- Compile the custom SMT with Java 26 using `--release 21` so it remains
  compatible with the managed Connect worker JVM.
- Run contract, PII fail-closed, outbox/inbox, coverage, architecture, K8s, and
  OpenShift gates for every baseline change.
- Resolve and record image digests during environment promotion. Mutable tags in
  local compose files are not production provenance.
- Upgrade stateful component majors independently using rehearsed migration and
  rollback procedures; never combine them with an application framework major.

## Verification Commands

```bash
./gradlew --version
./gradlew testClasses --no-daemon --no-configuration-cache
./gradlew check --no-daemon --no-configuration-cache
bash scripts/verify-open-finance-services.sh
bash scripts/verify-open-finance-k8s-ocp.sh
docker compose config --quiet
docker compose -f docker-compose.open-finance-eventing.yml config --quiet
docker compose -f production/deployment/production-docker-compose.yml config --quiet
```

## Verification Record

The 2026-08-03 baseline passed the repository `check` lifecycle, standalone
Open Finance service tests and 85% coverage gates, SMT privacy and fail-closed
tests, Kubernetes and OpenShift deployment gates, Helm lint, and static Compose
validation for all three environments. The Open Finance infrastructure module
reported 93.65% line coverage.

The files under `gradle/builds/` are reference build profiles, not standalone
Gradle 9 builds: Gradle 9 removed the legacy `-b/--build-file` launcher option.
Their explicit dependency coordinates are aligned with this baseline, while the
executable root and service builds remain the authoritative verification path.

The NVD-backed dependency vulnerability scan remains a CI/promotion gate and is
intentionally skipped by the local Gradle preflight when `NVD_API_KEY` is not
set. A production promotion must provide that key and retain the scan report as
release evidence.
