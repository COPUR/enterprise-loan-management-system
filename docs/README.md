# Enterprise Loan Management System Documentation

## Overview
This is the top-level documentation hub for architecture, operations, security, testing, and implementation guidance.

## Recent Changes (August 2026)
- Runtime/build baseline aligned to **OpenJDK 26**, **Gradle 9.6.1**, **Spring Boot 4.1.0**, and **Spring Cloud 2025.1.2**.
- Added the governed component matrix in `migration/COMPONENT_BASELINE_2026.md`.
- Added MongoDB analytics normalization and migration guidance:
  - `architecture/MONGODB_BCNF_DKNF_BASELINE.md`
  - `../scripts/mongodb/migrate-open-finance-analytics.sh`
  - `../scripts/validation/validate-mongodb-analytics-design.sh`
- Added service-mesh organizational and capability architecture documentation:
  - `architecture/ORGANIZATIONAL_BIG_PICTURE_AS_IS_TO_BE.md`
  - `architecture/ENTERPRISE_CAPABILITY_MAP.md`
  - `architecture/REPOSITORY_CLEAN_CODING_REVIEW.md`
  - `architecture/WAVE_B_LEGACY_ROOT_RATIONALIZATION_PLAN.md`
  - `GENERAL_BACKLOG.md`
- Updated core indexes and root README links to current file locations.

## Core References
- `../DOCUMENTATION_INDEX.md` - Root documentation index (cross-repo view)
- `DOCUMENTATION_INDEX.md` - Docs-local index (category view)
- `COMPREHENSIVE_SYSTEM_ANALYSIS.md` - System-wide analysis
- `DEPLOYMENT_READY_STATUS.md` - Deployment readiness status
- `KNOWLEDGE_TRANSFER.md` - Operations and onboarding transfer

## Architecture
- `architecture/overview/ARCHITECTURE_CATALOGUE.md`
- `architecture/overview/SECURE_MICROSERVICES_ARCHITECTURE.md`
- `architecture/README.md`
- `architecture/DIAGRAM_REFERENCE_INDEX.md`
- `architecture/MONGODB_BCNF_DKNF_BASELINE.md`
- `architecture/ORGANIZATIONAL_BIG_PICTURE_AS_IS_TO_BE.md`
- `architecture/ENTERPRISE_CAPABILITY_MAP.md`
- `architecture/REPOSITORY_CLEAN_CODING_REVIEW.md`
- `architecture/REPOSITORY_STRUCTURE_POLICY.md`
- `architecture/MODULE_OWNERSHIP_MAP.md`
- `architecture/WAVE_B_LEGACY_ROOT_RATIONALIZATION_PLAN.md`
- `GENERAL_BACKLOG.md`
- `architecture/adr/` - Core ADRs
- `architecture/decisions/` - Extended ADRs

## Implementation & Enterprise Architecture
- `enterprisearchitecture/README.md`
- `enterprisearchitecture/implementation-development/README-TESTING.md`
- `enterprisearchitecture/implementation-development/COMPREHENSIVE_TESTING_STRATEGY.md`
- `enterprisearchitecture/implementation-development/TDD_IMPLEMENTATION_GUIDE.md`
- `enterprisearchitecture/application-architecture/integration-catalog.md`
- `enterprisearchitecture/data-architecture/overview.md`
- `enterprisearchitecture/technology-radar/current-stack.md`

## API, Deployment, and Operations
- `API_DOCUMENTATION_GUIDE.md`
- `API_REFERENCE_GUIDE.md`
- `DEPLOYMENT_GUIDE_COMPREHENSIVE.md`
- `deployment/local-development.md`
- `DEPLOYMENT.md`
- `SIT_INTEGRATION_TEST_REPORT.md`
- `POSTMAN_TESTING_GUIDE.md`
- `LOAD_TESTING_MANUAL.md`

## Security & Compliance
- `OAuth2.1-Architecture-Guide.md`
- `architecture/overview/SECURE_MICROSERVICES_ARCHITECTURE.md`
- `enterprisearchitecture/compliance-security/PCI_DSS_V4_COMPLIANCE_MAPPING.md`
- `enterprisearchitecture/compliance-security/FAPI2_DPOP_ANALYSIS.md`
- `enterprisearchitecture/compliance-security/SENSITIVE_DATA_MANAGEMENT.md`

## Visual Architecture Assets
- `images/security/` - Rendered architecture/security diagrams
- `puml/` - PlantUML sources
- `puml/service-mesh/` - Runtime, organizational as-is/to-be, and capability-map diagrams
- `ci-cd.puml`
- `ci-cd.svg`

## Validation Scripts
- `../scripts/validation/validate-documentation.sh`
- `../scripts/validation/validate-mongodb-analytics-design.sh`
- `../scripts/run-validation.sh`

## Baseline
- Java: `26`
- Gradle: `9.3.1`
- Spring Boot: `3.3.6`

---
Last Updated: February 2026
