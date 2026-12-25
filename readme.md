# Enterprise Loan Management and Open Finance Platform

This repository is the current source authority for a domain-driven banking, lending, payments, Islamic finance, and Open Finance platform. It contains the implementation, governed architecture, deployment assets, contracts, and evidence used to extract independently deployable services into the private [`fintechbankx`](https://github.com/fintechbankx) organization.

> **Maturity:** this is an active productionization and repository-extraction program. Repository creation, documentation, passing tests, or a successful deployment does not by itself authorize production use. Every extracted service retains a `Not Started` cutover gate until reconciliation, security, rollback, operational, and accountable human approvals are complete.

## Technology Baseline

| Area | Baseline |
|---|---|
| Java | OpenJDK 25 LTS |
| Application framework | Spring Boot 4.1 / Spring Framework 7 |
| Persistence | PostgreSQL, Hibernate 7, Flyway |
| Event integration | Transactional outbox/inbox, Debezium, Kafka, Kafka Connect |
| Cache | Redis cache-aside; never transaction authority |
| Security | OAuth 2.1, FAPI 2.0 profile, DPoP, mTLS, external secrets |
| Runtime | Kubernetes and OpenShift with Istio-compatible controls |
| Observability | OpenTelemetry, Micrometer, Prometheus, Grafana, structured logs |

## Domain Boundaries

The codebase follows Domain-Driven Design and hexagonal architecture. Bounded contexts include customer, lending, payment, risk, compliance, Open Finance, and AmanahFi capabilities. Domain code owns business invariants and remains independent of Spring, JPA, messaging, and transport concerns. Application services orchestrate use cases through ports; infrastructure modules provide adapters.

The target organization topology contains 34 governed repositories across these portfolios:

- Open Finance provider services for consent, payment initiation/execution, financial data, Confirmation of Payee, open data, insurance, FX, onboarding, risk, and compliance.
- Core banking services for customer profile, loan lifecycle, and payment processing.
- Platform services for API gateway, identity, event streaming, observability, GitOps, infrastructure, and Java build conventions.
- Contract, shared-kernel, Kafka Connect ACL, and architecture-governance repositories.

The canonical repository and ownership manifest is [`governance/github/organization-topology.yaml`](governance/github/organization-topology.yaml). The current GitHub control evidence is in [`docs/architecture/GITHUB_ORGANIZATION_CONTROL_AUDIT_2026-08-03.md`](docs/architecture/GITHUB_ORGANIZATION_CONTROL_AUDIT_2026-08-03.md).

## Integration Guarantees

- Aggregate state and an outbox record commit in the same local PostgreSQL transaction, eliminating application dual-writes.
- Debezium reads logical replication changes and Kafka Connect routes canonical facts after fail-closed contract, access-control, and PII transformations.
- Kafka facts and commands remain separate. Consumers use durable inbox uniqueness, idempotent side effects, bounded delayed retries, poison-message handling, and DLT recovery.
- `traceparent`, correlation, causation, tenant, and event identifiers cross asynchronous boundaries for audit and distributed tracing.
- Redis accelerates cache-aside reads but is excluded from consistency and transaction guarantees.
- Cross-context database access is forbidden; versioned OpenAPI, AsyncAPI, and event schemas form the external contract.

See [`OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md`](docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md) for the provider integration design.

## Security and Audit

Provider interfaces use the governed financial-grade API profile. Workload identities are least-privilege, service-account token mounting is disabled unless required, and secrets are supplied by External Secrets or CSI/Vault integrations. PII must be minimized before Kafka persistence and excluded from operational logs. Regulatory provider failures fail closed or enter mandatory manual review.

Audit evidence is append-only and correlation-aware. CI evidence supports decisions but does not replace security, compliance, operations, or production approvals.

## Build and Verify

Prerequisites are OpenJDK 25 LTS, Docker where integration tests require containers, and access to configured dependency repositories.

```bash
./gradlew clean test
./gradlew archTest
bash tools/validation/validate-github-ddd-topology.sh
```

Targeted module tests are preferred during development; the combined release gates remain authoritative before promotion. Coverage for changed production code must remain at or above 85% unless a stricter module rule applies.

## Local Infrastructure

```bash
docker compose up -d postgres redis kafka keycloak
```

Local infrastructure is for development and verification. Production workloads use externally managed secrets, durable storage, network policy, observability, backup/restore controls, and approved Kubernetes/OpenShift overlays.

## Documentation

- [`docs/README.md`](docs/README.md): documentation catalogue and authority rules.
- [`docs/architecture/overview/ARCHITECTURE_CATALOGUE.md`](docs/architecture/overview/ARCHITECTURE_CATALOGUE.md): architecture catalogue.
- [`docs/architecture/DIAGRAM_REFERENCE_INDEX.md`](docs/architecture/DIAGRAM_REFERENCE_INDEX.md): C4 and PlantUML diagram index.
- [`docs/architecture/REPOSITORY_STRUCTURE_POLICY.md`](docs/architecture/REPOSITORY_STRUCTURE_POLICY.md): repository and bounded-context policy.
- [`docs/architecture/MODULE_OWNERSHIP_MAP.md`](docs/architecture/MODULE_OWNERSHIP_MAP.md): module ownership map.
- [`docs/GENERAL_BACKLOG.md`](docs/GENERAL_BACKLOG.md): canonical delivery backlog.
- [`docs/operations/README.md`](docs/operations/README.md): operations and evidence entry point.

## Contribution Controls

Use a `codex/*` or approved feature branch, signed conventional commits, reviewed pull requests, and the repository quality gates. Do not commit credentials, private keys, PII, generated build output, or environment-specific secret values. Architecture boundary changes require an ADR and updates to governed ownership metadata.


## Enterprise Architecture Showcase

### Core Modules & BIAN Service Domain Mapping

| Module / Context | BIAN Service Domain | Responsibility |
| --- | --- | --- |
| `loan-context` | Consumer Loan | Loan origination, amortization, repayment schedules, and lifecycle state |
| `payment-context` | Payment Execution | Payment initiation, idempotency, settlement, and ledger postings |
| `customer-context` | Party Reference Data | Customer onboarding, KYC tiers, and profile management |
| `risk-context` | Credit Risk Models | Credit scoring, bureau integration, and limit assessment |
| `compliance-context` | Regulatory Compliance | AML/sanctions screening, audit trails, and policy enforcement |
| `open-finance-context` & `services/openfinance-*` | Open Banking / Consent | UAE Open Finance v2 consents, data sharing, and confirmation of payee |
| `amanahfi-platform` | API Gateway, CBDC & Islamic Finance | FAPI 2.0 + RFC 9449 DPoP verification, replay protection, Murabaha, and CBDC wallets |

### High-Level Architecture

```mermaid
flowchart LR
    Client["Client / TPP (FAPI 2.0 + DPoP)"] --> GW["amanahfi-platform/api-gateway"]
    GW --> Loan["loan-context (Consumer Loan)"]
    GW --> Pay["payment-context (Payment Execution)"]
    GW --> OF["open-finance-context & services/openfinance-*"]
    Loan --> Kafka["Kafka / Transactional Outbox"]
    Pay --> Kafka
    OF --> Kafka
    Kafka --> Comp["compliance-context & risk-context"]
```

### Canonical Contracts & Hygiene Inventory
- **API & Event Contracts**: See [`api-contracts/`](api-contracts/README.md) ([OpenAPI 3.1](api-contracts/openapi/elms-core-lending-openapi.yaml) | [AsyncAPI 3.0](api-contracts/asyncapi/elms-domain-events-asyncapi.yaml)).
- **Repo Inventory & Removal Records**: See [`docs/audit/ELMS-122-INVENTORY-AND-REMOVAL-RECORDS.md`](docs/audit/ELMS-122-INVENTORY-AND-REMOVAL-RECORDS.md).
