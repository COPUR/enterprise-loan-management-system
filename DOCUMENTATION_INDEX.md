# Documentation Index

Current as of: 2026-08-03

This is the root navigation page for the active architecture, delivery and operations documentation. Executable configuration and machine-readable governance override narrative documents when they disagree.

## Start Here

- [Repository overview](readme.md)
- [Documentation currency policy and audit](docs/enterprisearchitecture/project-management/DOCUMENTATION_CURRENT_STATE_AUDIT_2026-08-03.md)
- [Current project status](docs/enterprisearchitecture/project-management/PROJECT_STATUS.md)
- [Documentation index by domain](docs/DOCUMENTATION_INDEX.md)
- [Enterprise architecture index](docs/ENTERPRISE_ARCHITECTURE_INDEX.md)
- [Canonical backlog](docs/GENERAL_BACKLOG.md)

## Implemented Baseline

| Concern | Repository baseline | Authority |
|---|---|---|
| Java | 25 | [build.gradle](build.gradle) |
| Gradle | 9.6.1 | [wrapper properties](gradle/wrapper/gradle-wrapper.properties) |
| Spring Boot | 4.1.0 | [version catalogue](gradle/libs.versions.toml) |
| Spring Cloud | 2025.1.2 | [version catalogue](gradle/libs.versions.toml) |
| Architecture | DDD and hexagonal bounded contexts | [guardrails](docs/HEXAGONAL_ARCHITECTURE_GUARDRAILS.md) |
| Event integration | Aggregate/outbox, Debezium, Kafka, inbox | [Open Finance HLD](docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md) |
| Deployment | Kubernetes and OpenShift target | [deployment HLD](docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md) |

## Architecture

- [Architecture catalogue](docs/architecture/overview/ARCHITECTURE_CATALOGUE.md)
- [Architecture documentation hub](docs/architecture/README.md)
- [Architectural decisions](docs/ARCHITECTURAL_DECISIONS_EXPLANATION.md)
- [DDD repository topology](docs/architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md)
- [Module ownership map](docs/architecture/MODULE_OWNERSHIP_MAP.md)
- [Open Finance eventing principles](docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md)
- [Kafka and Debezium analysis](docs/architecture/OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md)
- [UAE v2 use-case mapping](docs/architecture/OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md)

## Governance And Planning

- [GitHub organization control audit](docs/architecture/GITHUB_ORGANIZATION_CONTROL_AUDIT_2026-08-03.md)
- [GitHub organization project portfolio](docs/enterprisearchitecture/project-management/GITHUB_ORGANIZATION_PROJECT_PORTFOLIO_2026-08-03.md)
- [Open Finance ADM closure](docs/enterprisearchitecture/project-management/OPEN_FINANCE_ADM_CYCLE_CLOSURE_2026-08-03.md)
- [Open Finance transition backlog](docs/enterprisearchitecture/project-management/OPEN_FINANCE_ADM_TRANSITION_BACKLOG_2026-08-03.md)
- [Open Finance retrospective](docs/enterprisearchitecture/project-management/OPEN_FINANCE_ADM_RETROSPECTIVE_2026-08-03.md)
- [Consolidated backlog categories](docs/CONSOLIDATED_BACKLOG_BY_CATEGORY_2026-03-10.md)

## Engineering And Operations

- [Development guide](docs/guides/README-DEV.md)
- [Testing guide](docs/enterprisearchitecture/implementation-development/README-TESTING.md)
- [API documentation guide](docs/API_DOCUMENTATION_GUIDE.md)
- [Docker architecture](docs/DOCKER_ARCHITECTURE.md)
- [Operations index](docs/operations/README.md)
- [Open Finance observability runbook](docs/operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md)
- [Local Kubernetes/Istio runbook](docs/technical/LOCAL_K8S_ISTIO_RUNBOOK.md)

## Security And Compliance

- [Security architecture](docs/architecture/security-architecture.puml)
- [FAPI and DPoP analysis](docs/enterprisearchitecture/compliance-security/FAPI2_DPOP_ANALYSIS.md)
- [PCI DSS v4 mapping](docs/enterprisearchitecture/compliance-security/PCI_DSS_V4_COMPLIANCE_MAPPING.md)
- [Sensitive-data management](docs/enterprisearchitecture/compliance-security/SENSITIVE_DATA_MANAGEMENT.md)
- [Data-at-rest policy](docs/architecture/DATA_AT_REST_POLICY.md)

## Historical Records

Migration assessments and dated transformation outputs preserve the state and decisions at their recorded dates. They are not current runtime specifications. See the [documentation current-state audit](docs/enterprisearchitecture/project-management/DOCUMENTATION_CURRENT_STATE_AUDIT_2026-08-03.md) for classification rules.
