# Diagram Reference Index

Current as of: 2026-08-06

PlantUML and C4 sources are the editable artifacts. The renderer below creates the
canonical SVG referenced by current documentation. Code, migrations, tests, and
deployment manifests take precedence over diagrams when they differ.

```bash
node scripts/validation/render-plantuml-diagrams.mjs
node scripts/validation/render-plantuml-diagrams.mjs --check
```

The renderer validates and renders all 36 `.puml`/`.uml` sources. It requires a
local `plantuml` executable. SVG copies below `docs/puml/**/images/` and older
generated-diagram directories are historical outputs; do not create new links to
them.

## Current Architecture Views

These diagrams describe the governed target architecture and distinguish the
current modular monorepo from independently deployable service extraction.

| View | Source | Canonical render |
|---|---|---|
| C4 system context | [source](system-context.puml) | [SVG](../images/c4/system-context.svg) |
| C4 container model | [source](container-diagram.puml) | [SVG](../images/c4/container-diagram.svg) |
| C4 payment components | [source](component-diagram.puml) | [SVG](../images/c4/component-diagram.svg) |
| C4 hexagonal model | [source](hexagonal-architecture.puml) | [SVG](../images/c4/hexagonal-architecture.svg) |
| C4 Kubernetes/OpenShift deployment | [source](deployment-diagram.puml) | [SVG](../images/c4/deployment-diagram.svg) |
| System architecture overview | [source](../puml/system-overview/system-architecture-overview.puml) | [SVG](../images/security/system-architecture-overview.svg) |
| Bounded-context map | [source](../puml/system-overview/bounded-context-map.puml) | [SVG](../images/security/bounded-context-map.svg) |
| Governed technology baseline | [source](../puml/system-overview/technology-stack-diagram.puml) | [SVG](../images/security/technology-stack-diagram.svg) |
| Kubernetes/OpenShift overview | [source](../puml/system-overview/deployment-architecture.puml) | [SVG](../images/security/deployment-architecture.svg) |
| OAuth/FAPI authorization flow | [source](oauth2-simple.puml) | [SVG](../images/architecture/oauth2-simple.svg) |
| Runtime security architecture | [source](security-architecture.puml) | [SVG](../images/architecture/security-architecture.svg) |
| Request security flow | [source](security-request-flow.uml) | [SVG](../images/architecture/security-request-flow.svg) |

## Integration And Domain Views

These are target contracts. They show local aggregate/outbox ownership, versioned
facts or commands, local inbox deduplication, and ACL boundaries; they do not
assert that every context is already an independently deployed production service.

| View | Source | Canonical render |
|---|---|---|
| Loan context | [source](../puml/bounded-contexts/loan-context-architecture.puml) | [SVG](../images/loan-context-architecture.svg) |
| Payment context | [source](../puml/bounded-contexts/payment-context-architecture.puml) | [SVG](../images/payment-context-architecture.svg) |
| Open Finance ecosystem | [source](../puml/cross-platform/open-finance-ecosystem.puml) | [SVG](../images/cross-platform/open-finance-ecosystem.svg) |
| Consented data-sharing detail | [source](../puml/cross-platform/cross-platform-data-sharing.puml) | [SVG](../images/cross-platform/cross-platform-data-sharing.svg) |
| Consented data-sharing summary | [source](../puml/cross-platform/data-sharing-simple.puml) | [SVG](../images/cross-platform/data-sharing-simple.svg) |
| Consent lifecycle detail | [source](../puml/cross-platform/multi-platform-consent-flow.puml) | [SVG](../images/cross-platform/multi-platform-consent-flow.svg) |
| Consent lifecycle summary | [source](../puml/cross-platform/multi-platform-consent-simple.puml) | [SVG](../images/cross-platform/multi-platform-consent-simple.svg) |
| AmanahFi context integration | [source](../puml/amanahfi-platform/bounded-context-integration.puml) | [SVG](../images/security/bounded-context-integration.svg) |
| AmanahFi Islamic architecture | [source](../puml/amanahfi-platform/islamic-banking-architecture.puml) | [SVG](../images/security/islamic-banking-architecture.svg) |
| CBDC payment flow | [source](../puml/amanahfi-platform/cbdc-payment-flow.puml) | [SVG](../images/security/cbdc-payment-flow.svg) |
| Sharia compliance flow | [source](../puml/amanahfi-platform/sharia-compliance-flow.puml) | [SVG](../images/security/sharia-compliance-flow.svg) |
| MasruFi framework integration | [source](../puml/masrufi-framework/framework-integration-architecture.puml) | [SVG](../images/security/framework-integration-architecture.svg) |
| Islamic finance product flow | [source](../puml/masrufi-framework/islamic-finance-product-flow.puml) | [SVG](../images/security/islamic-finance-product-flow.svg) |
| Multi-jurisdiction support | [source](../puml/masrufi-framework/multi-jurisdiction-support.puml) | [SVG](../images/security/multi-jurisdiction-support.svg) |

## Security Control References

These are control models. An item is implemented only when configuration, tests,
operational evidence, and environment ownership demonstrate it.

| View | Source | Canonical render |
|---|---|---|
| PCI DSS v4 control model | [source](../puml/security/pci-dss-v4-compliance-architecture.puml) | [SVG](../images/security/pci-dss-v4-compliance-architecture.svg) |
| Service-level security | [source](../puml/security/service-level-security.puml) | [SVG](../images/security/service-level-security.svg) |
| Data protection controls | [source](../puml/security/data-protection-layers.puml) | [SVG](../images/security/data-protection-layers.svg) |
| Implementation controls | [source](../puml/security/implementation-security-controls.puml) | [SVG](../images/security/implementation-security-controls.svg) |

## Service-Mesh Transformation References

The two `as-is` diagrams are preserved historical observations. The `to-be` and
cell views are reference target states, subject to platform approval and evidence.

| View | Source | Canonical render |
|---|---|---|
| Runtime as-is | [source](../puml/service-mesh/as-is-open-finance-runtime.puml) | [SVG](../puml/service-mesh/as-is-open-finance-runtime.svg) |
| Runtime target | [source](../puml/service-mesh/to-be-open-finance-service-mesh.puml) | [SVG](../puml/service-mesh/to-be-open-finance-service-mesh.svg) |
| Organization as-is | [source](../puml/service-mesh/organizational-as-is-big-picture.puml) | [SVG](../puml/service-mesh/organizational-as-is-big-picture.svg) |
| Organization target | [source](../puml/service-mesh/organizational-to-be-big-picture.puml) | [SVG](../puml/service-mesh/organizational-to-be-big-picture.svg) |
| Enterprise capability map | [source](../puml/service-mesh/enterprise-capability-map.puml) | [SVG](../puml/service-mesh/enterprise-capability-map.svg) |
| Cell-based multi-AZ reference | [source](../puml/service-mesh/cell-based-multi-az-reference-architecture.puml) | [SVG](../puml/service-mesh/cell-based-multi-az-reference-architecture.svg) |

## Review Rules

- Update a source and its canonical SVG in the same change.
- Do not model shared database tables between bounded contexts.
- Show domain events leaving through a transactional outbox and arriving through
  an inbox/idempotency boundary where at-least-once delivery applies.
- Label a proposed deployment, availability objective, or external integration as
  target/reference unless repository evidence proves it is operating.
