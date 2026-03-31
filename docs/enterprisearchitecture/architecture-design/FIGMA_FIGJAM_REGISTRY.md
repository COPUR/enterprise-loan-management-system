# Figma and FigJam Architecture Registry

This file is the canonical registry location for architecture presentation assets that move from holistic views to BDAT and down to LLD/data lifecycle views.

## Registry Metadata

- Registry owner: Enterprise Architecture Team
- Scope: TO-BE architecture storytelling, solutioning diagrams, sequence diagrams, and LLD references
- Source-of-truth path: `docs/enterprisearchitecture/architecture-design/FIGMA_FIGJAM_REGISTRY.md`
- Last update: 2026-03-31
- Slack collaboration workspace: [https://app.slack.com/client/T0AP2SQ0UAK](https://app.slack.com/client/T0AP2SQ0UAK)

## Board Catalog (Holistic -> BDAT -> LLD)

| Layer | Content Scope | Notation / Format | Figma/FigJam Link | Local Source |
|---|---|---|---|---|
| Holistic Enterprise View | Organization + capability + transformation narrative | TOGAF, capability map, operating model board | TBD - add FigJam board URL | `docs/puml/service-mesh/organizational-to-be-big-picture.svg` |
| Business (BDAT-B) | Value streams, domain ownership, governance lanes | capability and process maps | TBD - add FigJam board URL | `docs/architecture/ENTERPRISE_CAPABILITY_MAP.md` |
| Data (BDAT-D) | Data ownership, producer/consumer contracts, lifecycle checkpoints | lineage, lifecycle, data contracts | TBD - add FigJam board URL | `docs/enterprisearchitecture/data-architecture/overview.md` |
| Application (BDAT-A) | Bounded contexts, integration topology, API catalog | component + context maps | TBD - add FigJam board URL | `docs/enterprisearchitecture/application-architecture/integration-catalog.md` |
| Technology (BDAT-T) | Runtime topology, mesh, resilience/security controls | deployment and service-mesh views | TBD - add FigJam board URL | `docs/puml/service-mesh/to-be-open-finance-service-mesh.svg` |
| Security Deep Dive | DPoP, FAPI, trace context, zero-trust guardrails | security architecture and sequence overlays | TBD - add FigJam board URL | `docs/diagrams/FAPI 2.0 + DPoP Security Architecture.svg` |
| Sequence and Interaction | E2E request-to-response interaction walkthrough | UML sequence diagram | TBD - add FigJam board URL | `docs/application-architecture/sequence-diagrams/docs/application-architecture/sequence-diagrams/generated-diagrams/Loan Creation Sequence (Java 21 + FAPI 2.0).svg` |
| LLD and Implementation | Repo-level components, CI governance, contract validators | code-level architecture map + notes | TBD - add FigJam board URL | `docs/enterprisearchitecture/implementation-development/transformation/outputs/CELL_ARCHITECTURE_REPO_UPDATE_STATUS_2026-03-24.md` |

## Repo Reference Registry (LLD Repositories)

| Repo | Domain Stream | GitHub |
|---|---|---|
| fintechbankx-customer-profile-kyc-core | Customer / KYC | https://github.com/COPUR/fintechbankx-customer-profile-kyc-core |
| fintechbankx-governance-api-contracts-asyncapi-catalog | Governance / Contracts | https://github.com/COPUR/fintechbankx-governance-api-contracts-asyncapi-catalog |
| fintechbankx-governance-api-contracts-openapi-catalog | Governance / Contracts | https://github.com/COPUR/fintechbankx-governance-api-contracts-openapi-catalog |
| fintechbankx-governance-api-contracts-schema-registry | Governance / Contracts | https://github.com/COPUR/fintechbankx-governance-api-contracts-schema-registry |
| fintechbankx-governance-architecture-enablement-adr-runbooks | Governance / Architecture | https://github.com/COPUR/fintechbankx-governance-architecture-enablement-adr-runbooks |
| fintechbankx-governance-architecture-enablement-enterprise-architecture | Governance / Architecture | https://github.com/COPUR/fintechbankx-governance-architecture-enablement-enterprise-architecture |
| fintechbankx-lendingpayments-loan-lifecycle-core | Lending / Loan Lifecycle | https://github.com/COPUR/fintechbankx-lendingpayments-loan-lifecycle-core |
| fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration | Lending Payments | https://github.com/COPUR/fintechbankx-lendingpayments-payment-orchestration-bulk-orchestration |
| fintechbankx-lendingpayments-payment-orchestration-initiation-settlement | Lending Payments | https://github.com/COPUR/fintechbankx-lendingpayments-payment-orchestration-initiation-settlement |
| fintechbankx-lendingpayments-payment-orchestration-recurring-mandates | Lending Payments | https://github.com/COPUR/fintechbankx-lendingpayments-payment-orchestration-recurring-mandates |
| fintechbankx-lendingpayments-payment-orchestration-request-to-pay | Lending Payments | https://github.com/COPUR/fintechbankx-lendingpayments-payment-orchestration-request-to-pay |
| fintechbankx-openfinance-consent-auth-service | Open Finance | https://github.com/COPUR/fintechbankx-openfinance-consent-auth-service |
| fintechbankx-openfinance-corporate-data-business-financial | Open Finance | https://github.com/COPUR/fintechbankx-openfinance-corporate-data-business-financial |
| fintechbankx-openfinance-open-data-atm-directory | Open Finance | https://github.com/COPUR/fintechbankx-openfinance-open-data-atm-directory |
| fintechbankx-openfinance-open-data-products-catalog | Open Finance | https://github.com/COPUR/fintechbankx-openfinance-open-data-products-catalog |
| fintechbankx-openfinance-payee-metadata-banking-metadata | Open Finance | https://github.com/COPUR/fintechbankx-openfinance-payee-metadata-banking-metadata |
| fintechbankx-openfinance-payee-metadata-payee-verification | Open Finance | https://github.com/COPUR/fintechbankx-openfinance-payee-metadata-payee-verification |
| fintechbankx-openfinance-retail-data-personal-financial | Open Finance | https://github.com/COPUR/fintechbankx-openfinance-retail-data-personal-financial |
| fintechbankx-platform-delivery-iac-cicd-templates | Platform / Delivery | https://github.com/COPUR/fintechbankx-platform-delivery-iac-cicd-templates |
| fintechbankx-platform-delivery-iac-terraform-modules | Platform / Delivery | https://github.com/COPUR/fintechbankx-platform-delivery-iac-terraform-modules |
| fintechbankx-platform-event-streaming-kafka | Platform / Event Streaming | https://github.com/COPUR/fintechbankx-platform-event-streaming-kafka |
| fintechbankx-platform-identity-iam-keycloak-ldap | Platform / Identity | https://github.com/COPUR/fintechbankx-platform-identity-iam-keycloak-ldap |
| fintechbankx-platform-mesh-security-service-mesh | Platform / Mesh Security | https://github.com/COPUR/fintechbankx-platform-mesh-security-service-mesh |
| fintechbankx-platform-observability-sre-operations | Platform / Observability | https://github.com/COPUR/fintechbankx-platform-observability-sre-operations |
| fintechbankx-riskcompliance-compliance-evidence-core | Risk & Compliance | https://github.com/COPUR/fintechbankx-riskcompliance-compliance-evidence-core |
| fintechbankx-riskcompliance-risk-decisioning-core | Risk & Compliance | https://github.com/COPUR/fintechbankx-riskcompliance-risk-decisioning-core |

## Update Rules

- Every new FigJam/Figma board used in architecture reviews must be registered in this file.
- Each board entry must include:
  - exact board URL,
  - date,
  - owning architect/squad,
  - linked LLD repositories.
- `readme.md` and `docs/enterprisearchitecture/README.md` must reference this registry for discoverability.
