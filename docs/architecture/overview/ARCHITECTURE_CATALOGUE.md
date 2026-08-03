# Architecture Catalogue

Current as of: 2026-08-03

## System Scope

The repository is a Java 25/Spring Boot 4.1 enterprise finance platform organized around DDD bounded contexts and hexagonal architecture. It contains active application modules, platform components, Open Finance provider capabilities, Islamic finance frameworks, infrastructure definitions and transformation governance.

The monorepo is the current source and production authority. The `fintechbankx` target organization contains 34 governed repository shells for independent deployment, but no shell becomes authoritative until its extraction, reconciliation, security, rollback and human approval gates pass.

## Bounded Contexts

| Context | Primary responsibility | Integration posture |
|---|---|---|
| Customer | Customer identity, profile and credit context | APIs and domain facts |
| Loan | Origination and loan lifecycle | APIs, loan facts and payment commands |
| Payment | Payment initiation and processing | Aggregate/outbox, commands, retries and DLT |
| Risk | Risk assessment and decision support | Synchronous decisions plus asynchronous facts |
| Compliance | KYC/AML and regulatory screening | Critical synchronous controls plus asynchronous monitoring |
| Open Finance | Consent, data sharing and payment initiation APIs | FAPI APIs, outbox/CDC and governed projections |
| AmanahFi/MasruFi | Islamic finance products and compliance | Versioned domain contracts |

The approved Open Finance target uses 18 business-service boundaries. See the [decomposition discovery](../OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md) and [UAE v2 mapping](../OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md).

## Layering Contract

```text
domain <- application <- infrastructure
```

- Domain: aggregates, value objects, domain events, policies and ports.
- Application: use-case orchestration, commands, queries and transaction boundaries.
- Infrastructure: HTTP, persistence, Kafka, Debezium, Redis, identity and deployment adapters.

JPA entities remain separate from domain aggregates. Cross-context dependencies target published contracts, not another service's internal application or persistence code.

## Integration Catalogue

| Interaction | Pattern | Reliability/security rule |
|---|---|---|
| Customer-facing command | HTTP/FAPI API | Authenticate, authorize, validate consent and idempotency |
| Local state and event | Aggregate plus outbox | One PostgreSQL ACID transaction |
| Fact publication | Debezium/Kafka Connect/Kafka | Durable CDC, fail-closed routing/contract/PII SMTs |
| Long-running intent | Kafka command topic | Service-owned command, stable partition key, inbox deduplication |
| Recoverable failure | Retry topics then DLT | Bounded delays, poison-message handling, audited replay |
| Query acceleration | Redis cache-aside | Database remains authoritative; cache loss must be survivable |
| Legacy CDC | Private raw topic plus stateful ACL | Raw schemas never exposed to domain consumers |

Detailed decisions are in the [Open Finance HLD](../OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md) and [Kafka/Debezium analysis](../OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md).

## Data Authority

- Each independently deployable service owns its schema/database boundary.
- PostgreSQL aggregate state is authoritative for transactional services.
- Outbox and inbox tables provide publication atomicity and consumer deduplication.
- Kafka facts are replayable integration contracts, not a substitute for service-owned state unless a bounded context explicitly adopts event sourcing.
- Redis and compacted projections are rebuildable read models.
- PII classification, retention, purpose and audit requirements apply at API, persistence, Connect and consumer boundaries.

## Runtime Baseline

| Component | Declared baseline |
|---|---|
| Java | 25 |
| Gradle | 9.6.1 |
| Spring Boot | 4.1.0 |
| Spring Framework | 7.0.8 |
| Spring Cloud | 2025.1.2 |
| Hibernate | 7.4.1.Final |
| PostgreSQL driver | 42.7.11 |
| Spring Kafka | 4.1.0 |
| Debezium Connect | 3.6.0.Final |

Container versions differ by local profile. `docker-compose.yml` preserves the Confluent/Zookeeper compatibility environment; `docker-compose.open-finance-eventing.yml` provides the Apache Kafka/KRaft Open Finance eventing profile.

## Security Architecture

- OAuth 2.1/FAPI controls, DPoP and mTLS are target security contracts.
- Keycloak provides the local identity platform; deployment-specific hardening remains required.
- Broker ACLs, connector identities and schema/classification allow-lists apply least privilege.
- SMT masking/hashing is defense in depth and does not replace consent or purpose authorization.
- Secrets must be externally injected; no production secret belongs in Git, Compose or image layers.

## Deployment Architecture

Kubernetes and OpenShift are target deployment platforms. Workloads require restricted runtime settings, readiness/liveness/startup probes, resource budgets, disruption controls, network policy, secret injection, telemetry and rollback evidence. See the [deployment HLD](../../operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md).

## Observability

OpenTelemetry trace context crosses HTTP, outbox, Kafka Connect headers and consumers. Prometheus/Grafana metrics cover API health, pool saturation, connector lag, consumer lag, WAL/slot pressure, DLT growth and outbox-to-Kafka latency. Structured logs must exclude unmasked PII. See the [observability runbook](../../operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md).

## Architecture Decisions

- [DDD](../adr/ADR-001-domain-driven-design.md)
- [Hexagonal architecture](../adr/ADR-002-hexagonal-architecture.md)
- [Saga pattern](../adr/ADR-003-saga-pattern.md)
- [Open Finance source of truth](../adr/ADR-007-open-finance-source-of-truth.md)
- [Open Finance bounded-context eventing](../decisions/ADR-015-open-finance-bounded-context-eventing-deployment.md)
- [Spring Boot 4 platform contract](../decisions/ADR-016-spring-boot-4-platform-contract.md)
- [Git organization and repository boundaries](../decisions/ADR-017-git-organization-ddd-repository-boundaries.md)

## Current Governance State

- Architecture baseline: conditionally closed for Open Finance.
- Implementation transition: backlog established; execution evidence incomplete.
- Repository cutover: all target repository gates `Not Started`.
- Production readiness: not asserted at repository level.
- External blockers: GitHub plan/security capability, organization-wide 2FA, named maintainers and formal stakeholder approvals.

See the [project status](../../enterprisearchitecture/project-management/PROJECT_STATUS.md) for the current consolidated state.
