# Documentation Index

Current as of: 2026-08-03

## Authority And Status

- [Current project status](enterprisearchitecture/project-management/PROJECT_STATUS.md)
- [Documentation current-state audit](enterprisearchitecture/project-management/DOCUMENTATION_CURRENT_STATE_AUDIT_2026-08-03.md)
- [Canonical backlog](GENERAL_BACKLOG.md)
- [Architecture decisions](ARCHITECTURAL_DECISIONS_EXPLANATION.md)
- [Enterprise architecture index](ENTERPRISE_ARCHITECTURE_INDEX.md)

The active baseline is Java 25, Gradle 9.6.1, Spring Boot 4.1.0 and Spring Cloud 2025.1.2. Historical migration documents retain older version references intentionally.

## Architecture

- [Architecture hub](architecture/README.md)
- [Architecture catalogue](architecture/overview/ARCHITECTURE_CATALOGUE.md)
- [Hexagonal architecture guardrails](HEXAGONAL_ARCHITECTURE_GUARDRAILS.md)
- [Repository structure policy](architecture/REPOSITORY_STRUCTURE_POLICY.md)
- [DDD organization topology](architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md)
- [Open Finance provider HLD](architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md)
- [Open Finance service decomposition](architecture/OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md)
- [Open Finance Kafka/Debezium analysis](architecture/OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md)
- [UAE Open Finance v2 mapping](architecture/OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md)

## Enterprise Architecture

- [TOGAF/ADM hub](enterprisearchitecture/README.md)
- [Architecture vision](enterprisearchitecture/architecture-vision/vision-document.md)
- [Business capability model](enterprisearchitecture/business-architecture/capability-model.md)
- [Data architecture](enterprisearchitecture/data-architecture/overview.md)
- [Integration catalogue](enterprisearchitecture/application-architecture/integration-catalog.md)
- [Current technology radar](enterprisearchitecture/technology-radar/current-stack.md)
- [Open Finance ADM closure](enterprisearchitecture/project-management/OPEN_FINANCE_ADM_CYCLE_CLOSURE_2026-08-03.md)
- [Organization project portfolio](enterprisearchitecture/project-management/GITHUB_ORGANIZATION_PROJECT_PORTFOLIO_2026-08-03.md)

## Delivery And Testing

- [Transformation plan](enterprisearchitecture/implementation-development/MICROSERVICES_TRANSFORMATION_PLAN.md)
- [Gap analysis and roadmap](enterprisearchitecture/implementation-development/MICROSERVICES_GAP_ANALYSIS_AND_ROADMAP.md)
- [Testing guide](enterprisearchitecture/implementation-development/README-TESTING.md)
- [TDD implementation guide](enterprisearchitecture/implementation-development/TDD_IMPLEMENTATION_GUIDE.md)
- [Service data ownership](enterprisearchitecture/implementation-development/SERVICE_DATA_OWNERSHIP_MATRIX.md)
- [Service API contracts](enterprisearchitecture/implementation-development/SERVICE_API_CONTRACTS_INDEX.md)
- [Observability baseline](enterprisearchitecture/implementation-development/OBSERVABILITY_BASELINE.md)

## Operations And Security

- [Operations hub](operations/README.md)
- [Kubernetes/OpenShift deployment](operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
- [Open Finance observability](operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md)
- [Local Kubernetes/Istio](technical/LOCAL_K8S_ISTIO_RUNBOOK.md)
- [FAPI/DPoP analysis](enterprisearchitecture/compliance-security/FAPI2_DPOP_ANALYSIS.md)
- [PCI DSS v4 mapping](enterprisearchitecture/compliance-security/PCI_DSS_V4_COMPLIANCE_MAPPING.md)
- [Sensitive-data management](enterprisearchitecture/compliance-security/SENSITIVE_DATA_MANAGEMENT.md)

## Diagrams

- [C4 Level 1 - System context](architecture/system-context.puml)
- [C4 Level 2 - Container architecture](architecture/container-diagram.puml)
- [C4 Level 3 - Payment Initiation components](architecture/component-diagram.puml)
- [C4 Level 4 - Kubernetes/OpenShift deployment](architecture/deployment-diagram.puml)
- [Supplementary hexagonal DDD view](architecture/hexagonal-architecture.puml)
- [Rendered diagram index](architecture/DIAGRAM_REFERENCE_INDEX.md)
- [PlantUML source tree](puml/)

## Validation

```bash
node tools/validation-node/src/bin/documentation-audit.mjs --strict
npm --prefix tools/validation-node test
```
