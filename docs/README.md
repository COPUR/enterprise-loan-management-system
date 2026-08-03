# Documentation Hub

Current as of: 2026-08-03

The active repository baseline is Java 25, Gradle 9.6.1, Spring Boot 4.1.0 and Spring Cloud 2025.1.2. Use executable configuration and machine-readable governance when a historical narrative disagrees.

## Current State

- [Project status](enterprisearchitecture/project-management/PROJECT_STATUS.md)
- [Documentation audit](enterprisearchitecture/project-management/DOCUMENTATION_CURRENT_STATE_AUDIT_2026-08-03.md)
- [Canonical backlog](GENERAL_BACKLOG.md)
- [Organization project portfolio](enterprisearchitecture/project-management/GITHUB_ORGANIZATION_PROJECT_PORTFOLIO_2026-08-03.md)

## Architecture

- [Architecture hub](architecture/README.md)
- [Architecture catalogue](architecture/overview/ARCHITECTURE_CATALOGUE.md)
- [Enterprise architecture index](ENTERPRISE_ARCHITECTURE_INDEX.md)
- [DDD repository topology](architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md)
- [Open Finance provider HLD](architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md)
- [Diagram index](architecture/DIAGRAM_REFERENCE_INDEX.md)

## Engineering

- [Development guide](guides/README-DEV.md)
- [Testing guide](enterprisearchitecture/implementation-development/README-TESTING.md)
- [TDD guide](enterprisearchitecture/implementation-development/TDD_IMPLEMENTATION_GUIDE.md)
- [API documentation guide](API_DOCUMENTATION_GUIDE.md)
- [Docker architecture](DOCKER_ARCHITECTURE.md)

## Operations And Security

- [Operations hub](operations/README.md)
- [Kubernetes/OpenShift deployment](operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
- [Observability runbook](operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md)
- [FAPI/DPoP analysis](enterprisearchitecture/compliance-security/FAPI2_DPOP_ANALYSIS.md)
- [PCI DSS v4 mapping](enterprisearchitecture/compliance-security/PCI_DSS_V4_COMPLIANCE_MAPPING.md)

## Historical Records

The migration, performance and dated transformation-output directories retain prior baselines for auditability. They are not current build or production-readiness instructions.

## Validate

```bash
node tools/validation-node/src/bin/documentation-audit.mjs --strict
npm --prefix tools/validation-node test
```
