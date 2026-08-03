# Enterprise Architecture Documentation Index

## Overview

This documentation follows TOGAF Enterprise Architecture principles with BDAT (Business, Data, Application, Technology) categorization and Domain Level structure for the Enterprise Loan Management System.

## Architecture Categories

### Business Architecture
- **Domain Models**: Core business domain definitions and bounded contexts
  - [Domain Model](business-architecture/domain-models/domain-model.puml)
  - [Bounded Contexts](business-architecture/domain-models/bounded-contexts.puml)
- **Use Cases**: Business scenarios and banking workflows
  - [UAE Open Finance v2.0 Use Case and Microservice Mapping](architecture/OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md)
  - [Technology Use Case Mapping](business-architecture/use-cases/TECHNOLOGY_USECASE_MAPPING.md)
  - [Banking Workflow](business-architecture/use-cases/banking-workflow.puml)
- **Scenarios**: Business case demonstrations and showcase scenarios
  - [Technology Showcase Summary](business-architecture/scenarios/TECHNOLOGY_SHOWCASE_SUMMARY.md)
  - [Showcase Scenarios](business-architecture/scenarios/SHOWCASE_SCENARIOS.md)

### Application Architecture
- **Microservices**: Service architecture and component designs
  - [Open Finance Microservice Decomposition](architecture/OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md)
  - [DDD Git Organization and Repository Topology](architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md)
  - [Component Diagram](application-architecture/microservices/component-diagram.puml)
  - [Microservices Architecture](application-architecture/microservices/microservices-architecture-diagram.puml)
  - [Hexagonal Architecture](application-architecture/microservices/hexagonal-architecture.puml)
  - [Simple Architecture](application-architecture/microservices/simple-architecture.puml)
  - [Gradle 9 Microservices Upgrade Report](application-architecture/microservices/GRADLE_9_MICROSERVICES_UPGRADE_REPORT.md)
- **API Specifications**: RESTful and GraphQL API documentation
  - [OpenFinance API Documentation](application-architecture/api-specifications/OPENFINANCE_API_DOCUMENTATION.md)
- **Integration Patterns**: SAGA patterns and workflow orchestration
  - [Open Finance Kafka and Debezium Integration Analysis](architecture/OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md)
  - [SAGA Workflow Diagram](application-architecture/integration-patterns/saga-workflow-diagram.puml)
- **Sequence Diagrams**: Process flow visualizations
  - [Loan Creation Sequence](application-architecture/sequence-diagrams/loan-creation-sequence.puml)
  - [Payment Processing Sequence](application-architecture/sequence-diagrams/payment-processing-sequence.puml)

### Data Architecture
- **Data Models**: Database schemas and entity relationships
  - [ER Diagram](data-architecture/data-models/er-diagram.puml)
  - [Database Isolation Diagram](data-architecture/data-models/database-isolation-diagram.puml)

### Technology Architecture
- **Infrastructure Diagrams**: Cloud and infrastructure architecture
  - [AWS EKS Architecture](technology-architecture/infrastructure-diagrams/aws-eks-architecture.puml)
  - [Cache Performance Architecture](technology-architecture/infrastructure-diagrams/cache-performance-architecture.puml)
- **Infrastructure**: Technology stack and modernization reports
  - [Gradle Modernization Report](technology-architecture/infrastructure/GRADLE_MODERNIZATION_REPORT.md)
  - [Redis ElastiCache Documentation](technology-architecture/infrastructure/REDIS_ELASTICACHE_DOCUMENTATION.md)
  - [Cache Performance Tests](technology-architecture/infrastructure/CACHE_PERFORMANCE_TESTS.md)
- **Deployment**: Deployment guides and infrastructure setup
  - [AWS EKS Deployment Complete](technology-architecture/deployment/AWS_EKS_DEPLOYMENT_COMPLETE.md)
  - [Gitpod Deployment](technology-architecture/deployment/GITPOD_DEPLOYMENT.md)
  - [CI/CD Pipeline](technology-architecture/deployment/ci-cd-pipeline.puml)
- **Monitoring**: System monitoring and observability
  - [System Status Report](technology-architecture/monitoring/SYSTEM_STATUS_REPORT.md)
  - [Monitoring Documentation](technology-architecture/monitoring/MONITORING_DOCUMENTATION.md)
  - [Monitoring Observability](technology-architecture/monitoring/monitoring-observability.puml)

### Security Architecture
- **Compliance**: FAPI and regulatory compliance documentation
  - [FAPI MCP LLM Interface Summary](security-architecture/compliance/FAPI_MCP_LLM_INTERFACE_SUMMARY.md)
- **Security Models**: Security architecture and authentication patterns
  - [FAPI Security Architecture](security-architecture/security-models/fapi-security-architecture.puml)
  - [Security Architecture Diagram](security-architecture/security-models/security-architecture-diagram.puml)

### Enterprise Governance
- **ADM Cycle Governance**
  - [Open Finance ADM Cycle Closure](enterprisearchitecture/project-management/OPEN_FINANCE_ADM_CYCLE_CLOSURE_2026-08-03.md)
  - [Open Finance ADM Transition Backlog](enterprisearchitecture/project-management/OPEN_FINANCE_ADM_TRANSITION_BACKLOG_2026-08-03.md)
  - [Open Finance ADM Retrospective](enterprisearchitecture/project-management/OPEN_FINANCE_ADM_RETROSPECTIVE_2026-08-03.md)
  - [GitHub Organization Project Portfolio](enterprisearchitecture/project-management/GITHUB_ORGANIZATION_PROJECT_PORTFOLIO_2026-08-03.md)
- **Standards**: Development and documentation standards
  - [Competitive Technology Analysis](enterprise-governance/standards/COMPETITIVE_TECHNOLOGY_ANALYSIS.md)
  - [Documentation Standards Complete](enterprise-governance/standards/DOCUMENTATION_STANDARDS_COMPLETE.md)
- **Figma and Diagram Registry**
  - [Figma/FigJam Architecture Registry](enterprisearchitecture/architecture-design/FIGMA_FIGJAM_REGISTRY.md)
  - [fintechbankx Enterprise Architecture GitHub Repository](https://github.com/COPUR/fintechbankx-governance-architecture-enablement-enterprise-architecture)
  - [Slack Collaboration Workspace](https://app.slack.com/client/T0AP2SQ0UAK)
  - [Microservices Transformation Task List (Migrated)](enterprisearchitecture/implementation-development/MICROSERVICES_TRANSFORMATION_TASK_LIST.md)
- **Documentation**: Project documentation and artifact summaries
  - [Repository Summary](enterprise-governance/documentation/REPOSITORY_SUMMARY.md)
  - [Documentation Update Summary](enterprise-governance/documentation/DOCUMENTATION_UPDATE_SUMMARY.md)
  - [Updated Artifacts Summary](enterprise-governance/documentation/UPDATED_ARTIFACTS_SUMMARY.md)
  - [Git Setup](enterprise-governance/documentation/GIT_SETUP.md)
- **Quality Assurance**: Testing frameworks and validation reports
  - [Testing Documentation](enterprise-governance/quality-assurance/TESTING.md)
  - [Regression Test Report](enterprise-governance/quality-assurance/REGRESSION_TEST_REPORT.md)
  - [Gitpod Validation Report](enterprise-governance/quality-assurance/GITPOD_VALIDATION_REPORT.md)
  - [TDD Coverage Visualization](enterprise-governance/quality-assurance/tdd-coverage-visualization.puml)

### Resilience and Fault Isolation
- [Service Criticality and Blast Radius Standard](enterprisearchitecture/architecture-design/SERVICE_CRITICALITY_BLAST_RADIUS_STANDARD.md)
- [Critical Services Blast Radius Register](enterprisearchitecture/project-management/CRITICAL_SERVICES_BLAST_RADIUS_REGISTER.md)
- [ST-039 Drill A Runbook](operations/ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md)
- [ST-039 Drill B Runbook](operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md)
- [ST-039 Drill C Runbook](operations/ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md)
- [ST-039 Drill Evidence Template](operations/ST-039_DRILL_EVIDENCE_TEMPLATE.md)

## Generated Diagrams

All PlantUML diagrams are automatically compiled to SVG and PNG formats for technical documentation and presentation purposes.

### Architecture Visualization Categories:
- **Business Domain Models**: Domain boundaries and business contexts
- **Application Sequences**: Process flows and service interactions  
- **Data Relationships**: Database schemas and data flow patterns
- **Technology Infrastructure**: Cloud architecture and deployment models
- **Security Compliance**: Authentication and authorization patterns

## Navigation

- [Business Architecture](business-architecture/)
- [Application Architecture](application-architecture/)
- [Data Architecture](data-architecture/)
- [Technology Architecture](technology-architecture/)
- [Security Architecture](security-architecture/)
- [Enterprise Governance](enterprise-governance/)

## Enterprise Architecture Compliance

This documentation structure follows:
- **TOGAF 9.2** Enterprise Architecture Framework
- **BDAT** categorization (Business, Data, Application, Technology)
- **Banking Industry Standards** for financial services architecture
- **Domain-Driven Design** principles for bounded context separation
- **Formal Banking Language** without emojis as per enterprise standards
