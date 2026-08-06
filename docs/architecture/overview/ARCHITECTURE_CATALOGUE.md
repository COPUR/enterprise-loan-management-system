# Enterprise Open Finance Provider - Architecture Catalogue

## Scope and Status

This catalogue is the current architectural orientation for the repository. The
project is in a productionization and bounded-context extraction cycle; it is
not globally declared production-ready. Executable configuration, migrations,
tests, and deployment manifests are authoritative over this catalogue.

## Baseline

| Area | Governed baseline |
|---|---|
| Runtime | OpenJDK 26, Gradle 9.6.1 |
| Application | Spring Boot 4.1.0, Spring Framework 7, Hibernate 7 |
| Data | PostgreSQL service-owned authority, Flyway, Redis cache-aside |
| Integration | Kafka contracts, Debezium 3.6 CDC, Kafka Connect ACL/PII SMT |
| Security | OAuth 2.1, FAPI 2.0, DPoP, mTLS, externally injected secrets |
| Platform | Kubernetes or OpenShift, GitOps, OpenTelemetry, Prometheus, Grafana/Tempo |

The exact component versions are maintained in
[the component baseline](../../migration/COMPONENT_BASELINE_2026.md).

## Architectural Rules

1. Bounded contexts own aggregate transactions and persistence schemas.
2. Domain models stay free of Spring and persistence annotations.
3. Cross-context facts originate from a transactional outbox and are captured by
   Debezium from committed WAL records.
4. Kafka consumers tolerate at-least-once delivery with a local inbox unique
   constraint; a duplicate claim is a successful no-op.
5. External provider integration is translated by a context-owned
   anti-corruption layer and exposed through a versioned external contract.
6. The Kafka Connect SMT fails closed on malformed contract data and applies PII
   filtering or salted hashing before a provider record reaches Kafka.
7. Redis is disposable cache-aside data, never an authorization or transaction
   authority.

## Views

| Question | Current source | Rendered view |
|---|---|---|
| Who integrates with the platform? | [C4 system context](../system-context.puml) | [SVG](../../images/c4/system-context.svg) |
| What are the service and data boundaries? | [C4 container model](../container-diagram.puml) | [SVG](../../images/c4/container-diagram.svg) |
| How does payment initiation work internally? | [C4 component model](../component-diagram.puml) | [SVG](../../images/c4/component-diagram.svg) |
| How is the runtime deployed? | [C4 deployment model](../deployment-diagram.puml) | [SVG](../../images/c4/deployment-diagram.svg) |
| How do bounded contexts interact? | [Context map](../../puml/system-overview/bounded-context-map.puml) | [SVG](../../images/security/bounded-context-map.svg) |
| How does the outbox/ACL model work? | [Outbox ACL HLD](../OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md) | [Diagram index](../DIAGRAM_REFERENCE_INDEX.md) |

## Documentation Governance

- [Diagram reference index](../DIAGRAM_REFERENCE_INDEX.md) maps every PlantUML/C4
  source to its canonical render and states whether it is current, target, or
  historical/reference material.
- [Core ADRs](../adr/) record decisions; [extended ADRs](../decisions/) cover
  platform and organization decisions.
- [Architecture guardrails](../ARCHITECTURE_GUARDRAILS.md) and
  [hexagonal guardrails](../../HEXAGONAL_ARCHITECTURE_GUARDRAILS.md) define
  change constraints.
- [Kubernetes/OpenShift deployment](../../operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
  defines the deployable target and its evidence gates.
