# Enterprise Open Finance Provider Documentation

This directory contains current architecture, operations, security, delivery,
and supporting enterprise-architecture material for the Enterprise Loan
Management System.

## Current Baseline

- OpenJDK 26
- Gradle 9.6.1
- Spring Boot 4.1.0 and Spring Cloud 2025.1.2
- PostgreSQL service-owned transaction authority and Redis cache-aside reads
- Kafka contracts, Debezium 3.6 CDC, and a fail-closed Open Finance SMT
- Kubernetes or OpenShift target deployment with external secret injection

The repository is in a productionization and bounded-context extraction cycle;
the platform is not globally declared production-ready.

## Start Here

- [Documentation index](DOCUMENTATION_INDEX.md)
- [Architecture overview](architecture/README.md)
- [Architecture catalogue](architecture/overview/ARCHITECTURE_CATALOGUE.md)
- [Diagram reference index](architecture/DIAGRAM_REFERENCE_INDEX.md)
- [Outbox and ACL HLD](architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md)
- [Component baseline](migration/COMPONENT_BASELINE_2026.md)
- [Local container runtime](DOCKER_ARCHITECTURE.md)
- [Kubernetes/OpenShift deployment](operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
- [Project status](enterprisearchitecture/project-management/PROJECT_STATUS.md)

## Documentation Authority

When material conflicts, use executable configuration/migrations/tests first,
then `governance/documentation/current-baseline.json`, then current ADRs and
HLDs. Archived and migration documents retain historical context only.

## Validation

```bash
node scripts/validation/render-plantuml-diagrams.mjs --check
node tools/validation-node/src/bin/documentation-audit.mjs
```
