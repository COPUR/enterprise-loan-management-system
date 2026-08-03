# Enterprise Architecture Index

Current as of: 2026-08-03

This index contains only artifacts present in the repository. The canonical ADM sequence is Preliminary and Phases A-H, with Requirements Management continuous across the cycle.

## Preliminary

- [Enterprise architecture principles](enterprisearchitecture/preliminary/ea-principles.md)
- [Hexagonal architecture guardrails](HEXAGONAL_ARCHITECTURE_GUARDRAILS.md)
- [Repository structure policy](architecture/REPOSITORY_STRUCTURE_POLICY.md)
- [DDD organization topology](architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md)

## Phase A: Architecture Vision

- [Architecture vision](enterprisearchitecture/architecture-vision/vision-document.md)
- [Open Finance provider HLD](architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md)

## Phase B: Business Architecture

- [Business capability model](enterprisearchitecture/business-architecture/capability-model.md)
- [Enterprise capability map](architecture/ENTERPRISE_CAPABILITY_MAP.md)
- [UAE Open Finance v2 use-case mapping](architecture/OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md)

## Phase C: Information Systems Architecture

- [Data architecture](enterprisearchitecture/data-architecture/overview.md)
- [Integration catalogue](enterprisearchitecture/application-architecture/integration-catalog.md)
- [Service data ownership matrix](enterprisearchitecture/implementation-development/SERVICE_DATA_OWNERSHIP_MATRIX.md)
- [Service API contracts index](enterprisearchitecture/implementation-development/SERVICE_API_CONTRACTS_INDEX.md)
- [Open Finance microservice decomposition](architecture/OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md)

## Phase D: Technology Architecture

- [Current technology radar](enterprisearchitecture/technology-radar/current-stack.md)
- [Docker architecture](DOCKER_ARCHITECTURE.md)
- [Open Finance Kubernetes/OpenShift deployment](operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
- [Open Finance observability](operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md)

## Phase E: Opportunities And Solutions

- [Open Finance integration architecture](enterprisearchitecture/opportunities-solutions/open-finance-integration-architecture.md)
- [Kafka and Debezium integration analysis](architecture/OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md)
- [Cross-platform alignment](enterprisearchitecture/architecture-design/OPEN_FINANCE_CROSS_PLATFORM_ALIGNMENT.md)

## Phase F: Migration Planning

- [Transformation plan](enterprisearchitecture/implementation-development/MICROSERVICES_TRANSFORMATION_PLAN.md)
- [Gap analysis and roadmap](enterprisearchitecture/implementation-development/MICROSERVICES_GAP_ANALYSIS_AND_ROADMAP.md)
- [Open Finance transition backlog](enterprisearchitecture/project-management/OPEN_FINANCE_ADM_TRANSITION_BACKLOG_2026-08-03.md)
- [Canonical backlog](GENERAL_BACKLOG.md)

## Phase G: Implementation Governance

- [GitHub organization control audit](architecture/GITHUB_ORGANIZATION_CONTROL_AUDIT_2026-08-03.md)
- [Organization project portfolio](enterprisearchitecture/project-management/GITHUB_ORGANIZATION_PROJECT_PORTFOLIO_2026-08-03.md)
- [Testing guide](enterprisearchitecture/implementation-development/README-TESTING.md)
- [Service criticality standard](enterprisearchitecture/architecture-design/SERVICE_CRITICALITY_BLAST_RADIUS_STANDARD.md)

## Phase H: Architecture Change Management

- [ADM cycle closure](enterprisearchitecture/project-management/OPEN_FINANCE_ADM_CYCLE_CLOSURE_2026-08-03.md)
- [ADM retrospective](enterprisearchitecture/project-management/OPEN_FINANCE_ADM_RETROSPECTIVE_2026-08-03.md)
- [Documentation current-state audit](enterprisearchitecture/project-management/DOCUMENTATION_CURRENT_STATE_AUDIT_2026-08-03.md)

## Security And Compliance

- [FAPI/DPoP analysis](enterprisearchitecture/compliance-security/FAPI2_DPOP_ANALYSIS.md)
- [PCI DSS v4 mapping](enterprisearchitecture/compliance-security/PCI_DSS_V4_COMPLIANCE_MAPPING.md)
- [Sensitive-data management](enterprisearchitecture/compliance-security/SENSITIVE_DATA_MANAGEMENT.md)
- [Enterprise anonymity standard](enterprisearchitecture/compliance-security/ENTERPRISE_ANONYMITY_SECURITY_STANDARD.md)

## Visual Models

- [C4 Level 1 - System context](architecture/system-context.puml)
- [C4 Level 2 - Container architecture](architecture/container-diagram.puml)
- [C4 Level 3 - Payment Initiation components](architecture/component-diagram.puml)
- [C4 Level 4 - Kubernetes/OpenShift deployment](architecture/deployment-diagram.puml)
- [Supplementary hexagonal DDD view](architecture/hexagonal-architecture.puml)
- [Cross-platform Open Finance ecosystem](puml/cross-platform/open-finance-ecosystem.puml)
- [Service-mesh PlantUML sources](puml/service-mesh/)
