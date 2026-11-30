# Enterprise Architecture Repository

Current as of: 2026-08-03

## Purpose

This directory organizes the active architecture repository using the canonical TOGAF ADM sequence. It contains target-state architecture and dated implementation evidence. Architecture completion does not imply production readiness or cutover approval.

## ADM Navigation

| ADM stage | Active evidence |
|---|---|
| Preliminary | [EA principles](preliminary/ea-principles.md), [repository structure policy](../architecture/REPOSITORY_STRUCTURE_POLICY.md) |
| Phase A: Vision | [Architecture vision](architecture-vision/vision-document.md), [Open Finance HLD](../architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md) |
| Phase B: Business | [Capability model](business-architecture/capability-model.md), [UAE use-case mapping](../architecture/OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md) |
| Phase C: Information Systems | [Data architecture](data-architecture/overview.md), [integration catalogue](application-architecture/integration-catalog.md) |
| Phase D: Technology | [Current stack](technology-radar/current-stack.md), [deployment HLD](../operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md) |
| Phase E: Opportunities | [Open Finance integration architecture](opportunities-solutions/open-finance-integration-architecture.md), [Kafka/Debezium analysis](../architecture/OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md) |
| Phase F: Migration | [Transformation plan](implementation-development/MICROSERVICES_TRANSFORMATION_PLAN.md), [ADM transition backlog](project-management/OPEN_FINANCE_ADM_TRANSITION_BACKLOG_2026-08-03.md) |
| Phase G: Governance | [GitHub control audit](../architecture/GITHUB_ORGANIZATION_CONTROL_AUDIT_2026-08-03.md), [project portfolio](project-management/GITHUB_ORGANIZATION_PROJECT_PORTFOLIO_2026-08-03.md) |
| Phase H: Change | [ADM closure](project-management/OPEN_FINANCE_ADM_CYCLE_CLOSURE_2026-08-03.md), [retrospective](project-management/OPEN_FINANCE_ADM_RETROSPECTIVE_2026-08-03.md) |

## Current Delivery State

- The implemented build baseline is Java 26, Gradle 9.6.1 and Spring Boot 4.1.0.
- The monorepo remains source and production authority.
- The 34 target repositories are governed shells until service-specific extraction and cutover gates pass.
- GitHub Project 1 governs portfolio/cutover readiness; Projects 2-5 partition all 54 execution stories.
- The Open Finance ADM architecture baseline is conditionally closed; implementation and formal approval remain open.

See [current project status](project-management/PROJECT_STATUS.md) and the [documentation audit](project-management/DOCUMENTATION_CURRENT_STATE_AUDIT_2026-08-03.md).

## Architecture Rules

1. A bounded context owns its domain model, database schema and deployment contract.
2. Domain modules contain no Spring or persistence annotations.
3. Cross-context writes use APIs or asynchronous contracts, never shared tables.
4. Aggregate and outbox writes share one local PostgreSQL transaction.
5. Debezium and Kafka are outside the synchronous mutation critical path.
6. Consumers use inbox deduplication and accept at-least-once delivery.
7. Redis is cache-aside and never authoritative.
8. PII and routing controls fail closed before records reach Kafka.
9. Kubernetes/OpenShift workloads use restricted security, health and disruption controls.
10. No narrative claim advances a production gate without current test and approval evidence.

## Implementation References

- [Testing guide](implementation-development/README-TESTING.md)
- [TDD implementation guide](implementation-development/TDD_IMPLEMENTATION_GUIDE.md)
- [Service data ownership](implementation-development/SERVICE_DATA_OWNERSHIP_MATRIX.md)
- [Service API contracts](implementation-development/SERVICE_API_CONTRACTS_INDEX.md)
- [Observability baseline](implementation-development/OBSERVABILITY_BASELINE.md)
- [Critical-services register](project-management/CRITICAL_SERVICES_BLAST_RADIUS_REGISTER.md)
- [ST-039 tracker](project-management/ST-039_PILOT_EXECUTION_TRACKER.md)

## Historical Material

Files under `migration-upgrade/` and dated transformation output directories capture earlier baselines and decisions. Use them for traceability, not current build or readiness instructions.
