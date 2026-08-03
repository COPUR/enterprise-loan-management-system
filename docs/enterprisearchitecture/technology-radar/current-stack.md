# Technology Radar: Current Repository Stack

Current as of: 2026-08-03

This radar records the versions and patterns declared in the repository. `ADOPT` means the default repository choice; it does not assert that every module or production environment has completed migration or operational approval.

## Authority

| Concern | Source |
|---|---|
| Java/toolchain | [`build.gradle`](../../../build.gradle), convention plugins |
| Gradle | [`gradle-wrapper.properties`](../../../gradle/wrapper/gradle-wrapper.properties) |
| Libraries/plugins | [`libs.versions.toml`](../../../gradle/libs.versions.toml) |
| Local infrastructure | [`docker-compose.yml`](../../../docker-compose.yml), [`docker-compose.open-finance-eventing.yml`](../../../docker-compose.open-finance-eventing.yml) |
| Deployment | [`k8s/`](../../../k8s/), [`infra/`](../../../infra/) |

## Adopt

### Languages And Frameworks

| Technology | Baseline | Use |
|---|---:|---|
| Java | 25 | Application and service runtime |
| Spring Boot | 4.1.0 | Application framework |
| Spring Framework | 7.0.8 | Dependency injection, transactions and web stack |
| Spring Data | 4.1.0 | Persistence abstractions |
| Spring Security | 7.1.0 | Resource server and authorization controls |
| Hibernate | 7.4.1.Final | JPA persistence adapter implementation |
| Gradle | 9.6.1 | Build and convention-plugin platform |

The Debezium Kafka Connect SMT is the documented runtime exception: it targets Java 21 class-file compatibility for the official Connect image. Application services remain on Java 25. See [ADR-016](../../../docs/architecture/decisions/ADR-016-spring-boot-4-platform-contract.md).

### Data And Integration

| Technology | Baseline/profile | Use |
|---|---|---|
| PostgreSQL | 15 compatibility profile; 17 Open Finance eventing profile | Transactional authority and logical replication |
| Flyway | 12.4.0 | Schema migration |
| Redis | 7 compatibility profile; 7.4 Open Finance profile | Cache-aside and ephemeral acceleration |
| Spring Kafka | 4.1.0 | Application producers/consumers |
| Apache Kafka | 4.3.1 Open Finance profile | Facts, commands, retries, DLTs and projections |
| Confluent Platform | 7.9.8 compatibility profile | Zookeeper-based local compatibility environment |
| Debezium Connect | 3.6.0.Final | Outbox CDC and Kafka Connect SMT chain |

### Testing And Quality

| Technology | Baseline | Control |
|---|---:|---|
| JUnit | 5.10.5 | Unit and integration testing |
| Testcontainers | 2.0.5 | PostgreSQL/Kafka adapter tests |
| ArchUnit | 1.4.1 | Architecture boundaries |
| JaCoCo | 0.8.14 | Coverage evidence |
| Checkstyle | 13.9.0 | Style gate |
| PMD | 7.21.0 | Static analysis |
| SpotBugs | 6.5.9 | Bytecode analysis |
| OWASP Dependency Check | 12.2.2 | Dependency vulnerability gate |

### Runtime And Observability

| Technology | Repository role |
|---|---|
| Kubernetes/OpenShift | Target orchestrators |
| Istio | Service-mesh security and traffic target |
| OpenTelemetry | Trace/metric/log context |
| Prometheus and Alertmanager | Metrics and alert evaluation |
| Grafana, Tempo and Loki | Dashboards, traces and logs |

## Trial

- Cell-based multi-AZ deployment for consent/payment paths. Local evidence exists; staging/prod-dr drills and approval remain open.
- Native image builds. Build definitions exist, but service-specific compatibility and operational evidence are required.
- Stateful legacy CDC canonical bridge. Architecture approved; implementation belongs to ST-049.
- Automated DLT management. Architecture/backlog defined; implementation belongs to ST-051.

## Assess

- Multi-region active-active service deployment where regulatory/data-consistency constraints permit.
- AI/ML decision support behind governed model-risk and human-oversight controls.
- Event sourcing only for bounded contexts with explicit audit/rebuild benefits; outbox is the default.
- Java preview features only in isolated experiments, never in the production baseline without an ADR.

## Hold

- Java 17/21/23/24 as application-service baselines.
- Spring Boot 2.x/3.x for newly changed application services.
- Shared databases or cross-context table access.
- Direct database-plus-Kafka dual writes.
- Redis as system of record.
- Raw database CDC exposed to domain consumers.
- Global exactly-once claims for external side effects.
- Production-readiness claims based solely on documentation or local tests.

## Upgrade Rules

1. The version catalogue and wrapper are authoritative for declared versions.
2. Dependency upgrades require compile/test, architecture, security and contract gates.
3. Runtime image upgrades require SBOM, vulnerability, compatibility and rollback evidence.
4. Framework migrations update ADRs, guides, Compose/Kubernetes contracts and current-state documentation together.
5. Historical migration records retain the versions valid when they were written.
