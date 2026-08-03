# Diagram Reference Index

Current as of: 2026-08-03

Only tracked sources and rendered assets are listed here.

## C4 Architecture Model

| Level or view | PlantUML source | Rendered asset |
|---|---|---|
| Level 1 - System context | [source](system-context.puml) | [SVG](../images/c4/system-context.svg) |
| Level 2 - Containers | [source](container-diagram.puml) | [SVG](../images/c4/container-diagram.svg) |
| Level 3 - Payment Initiation components | [source](component-diagram.puml) | [SVG](../images/c4/component-diagram.svg) |
| Level 4 - Kubernetes/OpenShift deployment | [source](deployment-diagram.puml) | [SVG](../images/c4/deployment-diagram.svg) |
| Supplementary hexagonal DDD view | [source](hexagonal-architecture.puml) | [SVG](../images/c4/hexagonal-architecture.svg) |
| Cross-platform ecosystem context | [source](../puml/cross-platform/open-finance-ecosystem.puml) | [SVG](../images/cross-platform/open-finance-ecosystem.svg) |

## System Overview

| View | PlantUML source | Rendered asset |
|---|---|---|
| System architecture | [source](../puml/system-overview/system-architecture-overview.puml) | [SVG](../images/security/system-architecture-overview.svg) |
| Bounded contexts | [source](../puml/system-overview/bounded-context-map.puml) | [SVG](../images/security/bounded-context-map.svg) |
| Technology stack | [source](../puml/system-overview/technology-stack-diagram.puml) | [SVG](../images/security/technology-stack-diagram.svg) |
| Deployment | [source](../puml/system-overview/deployment-architecture.puml) | [SVG](../images/security/deployment-architecture.svg) |

## Security And Compliance

| View | PlantUML source | Rendered asset |
|---|---|---|
| PCI DSS v4 | [source](../puml/security/pci-dss-v4-compliance-architecture.puml) | [SVG](../images/security/pci-dss-v4-compliance-architecture.svg) |
| Service security | [source](../puml/security/service-level-security.puml) | [SVG](../images/security/service-level-security.svg) |
| Data protection | [source](../puml/security/data-protection-layers.puml) | [SVG](../images/security/data-protection-layers.svg) |
| Implementation controls | [source](../puml/security/implementation-security-controls.puml) | [SVG](../images/security/implementation-security-controls.svg) |
| FAPI 2.0 and DPoP | [rendered diagram](../diagrams/FAPI%202.0%20%2B%20DPoP%20Security%20Architecture.svg) | [architecture narrative](KEYCLOAK_FAPI_DISTRIBUTED_CONSENT_ARCHITECTURE.md) |

## Bounded Contexts And Finance Frameworks

| View | PlantUML source | Rendered asset |
|---|---|---|
| Loan context | [source](../puml/bounded-contexts/loan-context-architecture.puml) | [SVG](../images/loan-context-architecture.svg) |
| Payment context | [source](../puml/bounded-contexts/payment-context-architecture.puml) | [SVG](../images/payment-context-architecture.svg) |
| AmanahFi integration | [source](../puml/amanahfi-platform/bounded-context-integration.puml) | [SVG](../images/security/bounded-context-integration.svg) |
| MasruFi integration | [source](../puml/masrufi-framework/framework-integration-architecture.puml) | [SVG](../images/security/framework-integration-architecture.svg) |

## Open Finance And Service Mesh

| View | Source | Rendered asset |
|---|---|---|
| Runtime as-is | [source](../puml/service-mesh/as-is-open-finance-runtime.puml) | [SVG](../puml/service-mesh/as-is-open-finance-runtime.svg) |
| Runtime to-be | [source](../puml/service-mesh/to-be-open-finance-service-mesh.puml) | [SVG](../puml/service-mesh/to-be-open-finance-service-mesh.svg) |
| Organization as-is | [source](../puml/service-mesh/organizational-as-is-big-picture.puml) | [SVG](../puml/service-mesh/organizational-as-is-big-picture.svg) |
| Organization to-be | [source](../puml/service-mesh/organizational-to-be-big-picture.puml) | [SVG](../puml/service-mesh/organizational-to-be-big-picture.svg) |
| Enterprise capabilities | [source](../puml/service-mesh/enterprise-capability-map.puml) | [SVG](../puml/service-mesh/enterprise-capability-map.svg) |
| Cell-based multi-AZ | [source](../puml/service-mesh/cell-based-multi-az-reference-architecture.puml) | Local source is the governed artifact |

## Maintenance

Render outputs from PlantUML sources and update this index in the same change. The documentation audit verifies local paths but does not prove that an SVG is visually synchronized with its source.
