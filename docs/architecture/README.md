# Architecture Documentation

This directory holds the current architecture material for the Enterprise Open
Finance Provider. It describes a Java 26, Spring Boot 4.1.0 platform built as
DDD bounded contexts with hexagonal adapters, service-owned authority, and
regulated Open Finance integrations.

## Authority Order

1. Executable build/configuration, migrations, tests, and deployment manifests.
2. `governance/documentation/current-baseline.json`.
3. ADRs and current HLDs in this directory.
4. Supporting diagrams and historical transformation material.

The system is in a productionization and repository-extraction cycle. A diagram
or design document is not a production-readiness claim.

## Core Model

- A bounded context owns its aggregate transactions and database schema.
- The domain layer remains free of Spring and persistence annotations.
- Aggregate state and an `event_outbox` row commit atomically in PostgreSQL.
- Debezium captures the committed WAL change; the application does not dual-write
  to Kafka.
- Kafka delivery is at least once. Consumers use a service-local inbox unique
  constraint and treat duplicate claims as successful no-ops.
- Kafka Connect SMTs validate contracts, promote trace context, enforce access
  policy, and mask or hash PII before the Kafka wire.
- Redis is cache-aside acceleration only; correctness falls back to PostgreSQL.
- External core, banking, insurance, FX, and decision-provider models are kept
  behind context-owned anti-corruption layers.

## Start Here

- [Diagram reference index](DIAGRAM_REFERENCE_INDEX.md)
- [Open Finance Outbox and ACL HLD](OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md)
- [Architecture guardrails](ARCHITECTURE_GUARDRAILS.md)
- [Hexagonal architecture guardrails](../HEXAGONAL_ARCHITECTURE_GUARDRAILS.md)
- [Open Finance Kubernetes/OpenShift deployment](../operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
- [Core ADRs](adr/)
- [Extended ADRs](decisions/)

## Diagram Validation

```bash
node scripts/validation/render-plantuml-diagrams.mjs
node scripts/validation/render-plantuml-diagrams.mjs --check
node tools/validation-node/src/bin/documentation-audit.mjs
```

The rendered SVGs are derived assets. Edit the `.puml`/`.uml` source rather than
the SVG.
