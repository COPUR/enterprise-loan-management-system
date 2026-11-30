# Documentation Index

This is the docs-local entry point for the active architecture and operations
material. Historical migration, transformation, and archive documents are
preserved as evidence; they do not override the current baseline.

## Current Sources

- [Root documentation hub](../DOCUMENTATION_INDEX.md)
- [Architecture overview](architecture/README.md)
- [Architecture catalogue](architecture/overview/ARCHITECTURE_CATALOGUE.md)
- [Diagram reference index](architecture/DIAGRAM_REFERENCE_INDEX.md)
- [Open Finance Outbox/ACL HLD](architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md)
- [Component baseline](migration/COMPONENT_BASELINE_2026.md)
- [Java 26 runtime baseline](migration/JAVA_26_RUNTIME_BASELINE.md)
- [Kubernetes/OpenShift deployment](operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md)
- [Local container runtime](DOCKER_ARCHITECTURE.md)
- [Knowledge transfer](KNOWLEDGE_TRANSFER.md)

## Domain and Delivery References

- [Open Finance capability HLDs](architecture/open-finance/capabilities/hld/)
- [Open Finance capability test suites](architecture/open-finance/capabilities/test-suites/)
- [Enterprise architecture](enterprisearchitecture/README.md)
- [Technology radar](enterprisearchitecture/technology-radar/current-stack.md)
- [Integration catalogue](enterprisearchitecture/application-architecture/integration-catalog.md)
- [Project status](enterprisearchitecture/project-management/PROJECT_STATUS.md)
- [Architecture decision records](architecture/adr/)
- [Extended architecture decisions](architecture/decisions/)

## Validation

```bash
node scripts/validation/render-plantuml-diagrams.mjs --check
node tools/validation-node/src/bin/documentation-audit.mjs
```

Current baseline: OpenJDK 26, Gradle 9.6.1, Spring Boot 4.1.0, Spring Cloud
2025.1.2. The platform is not globally declared production-ready.
