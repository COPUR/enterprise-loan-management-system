# Architecture Documentation

Current as of: 2026-08-03

## Baseline

The repository uses Java 25, Gradle 9.6.1, Spring Boot 4.1.0 and DDD/hexagonal bounded contexts. The monorepo remains source and production authority while target repositories progress through explicit extraction and cutover gates.

## Core Architecture

- [Architecture catalogue](overview/ARCHITECTURE_CATALOGUE.md)
- [Hexagonal architecture guardrails](../HEXAGONAL_ARCHITECTURE_GUARDRAILS.md)
- [Architecture guardrails](ARCHITECTURE_GUARDRAILS.md)
- [Repository structure policy](REPOSITORY_STRUCTURE_POLICY.md)
- [Module ownership map](MODULE_OWNERSHIP_MAP.md)
- [DDD organization topology](GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md)
- [Diagram index](DIAGRAM_REFERENCE_INDEX.md)

## C4 Model

- [Level 1 - System context](system-context.puml)
- [Level 2 - Container architecture](container-diagram.puml)
- [Level 3 - Payment Initiation component architecture](component-diagram.puml)
- [Level 4 - Kubernetes/OpenShift deployment](deployment-diagram.puml)
- [Supplementary hexagonal DDD view](hexagonal-architecture.puml)
- [Cross-platform Open Finance ecosystem context](../puml/cross-platform/open-finance-ecosystem.puml)

The C4 views describe the governed target architecture. Service-family containers summarize independently deployable bounded contexts; they do not authorize shared databases or cross-context transactions.

## Open Finance

- [Provider outbox/ACL HLD](OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md)
- [DDD eventing principles](OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md)
- [Kafka/Debezium integration analysis](OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md)
- [Microservice decomposition](OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md)
- [UAE v2 use-case mapping](OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md)
- [Cross-platform alignment](../enterprisearchitecture/architecture-design/OPEN_FINANCE_CROSS_PLATFORM_ALIGNMENT.md)

## Security, Data And Resilience

- [Keycloak/FAPI distributed consent](KEYCLOAK_FAPI_DISTRIBUTED_CONSENT_ARCHITECTURE.md)
- [Data-at-rest policy](DATA_AT_REST_POLICY.md)
- [MongoDB normalization baseline](MONGODB_BCNF_DKNF_BASELINE.md)
- [Service criticality and blast radius](../enterprisearchitecture/architecture-design/SERVICE_CRITICALITY_BLAST_RADIUS_STANDARD.md)
- [Cell boundary map](../enterprisearchitecture/architecture-design/ST-039_CELL_BOUNDARY_MAP.md)
- [Observability baseline](../enterprisearchitecture/implementation-development/OBSERVABILITY_BASELINE.md)

## Decisions

### Foundational ADRs

- [ADR-001 Domain-Driven Design](adr/ADR-001-domain-driven-design.md)
- [ADR-002 Hexagonal Architecture](adr/ADR-002-hexagonal-architecture.md)
- [ADR-003 Saga Pattern](adr/ADR-003-saga-pattern.md)
- [ADR-005 Istio Service Mesh](adr/ADR-005-istio-service-mesh.md)
- [ADR-006 Zero-Trust Security](adr/ADR-006-zero-trust-security.md)
- [ADR-007 Open Finance Source of Truth](adr/ADR-007-open-finance-source-of-truth.md)

### Current Platform ADRs

- [ADR-015 Open Finance Eventing and Deployment](decisions/ADR-015-open-finance-bounded-context-eventing-deployment.md)
- [ADR-016 Spring Boot 4 Platform Contract](decisions/ADR-016-spring-boot-4-platform-contract.md)
- [ADR-017 Git Organization and Repository Boundaries](decisions/ADR-017-git-organization-ddd-repository-boundaries.md)

## Current State

- Open Finance architecture baseline: conditionally closed.
- Implementation transition: planned, with evidence backlog open.
- Target repository cutover: all `Not Started`.
- Production readiness: evaluated per service and environment; not asserted globally.

See the [current project status](../enterprisearchitecture/project-management/PROJECT_STATUS.md) and [documentation audit](../enterprisearchitecture/project-management/DOCUMENTATION_CURRENT_STATE_AUDIT_2026-08-03.md).
