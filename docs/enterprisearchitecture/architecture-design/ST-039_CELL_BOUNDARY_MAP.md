# ST-039 Cell Boundary Map (Pilot Slice)

## Purpose

Define enforceable runtime boundaries for the first cell-based pilot that covers the Open Finance consent and payment initiation path.

Related story:
- ST-039 in `/Users/alicopur/Documents/GitHub/enterprise-loan-management-system/docs/GENERAL_BACKLOG.md`

## Pilot Scope

Pilot capabilities:
- Consent authorization
- Payment initiation and settlement handoff
- Payee verification dependency (read path only)
- Security and identity dependencies for token and policy validation

Pilot exclusion:
- Lending workflows
- Insurance workflows
- Full cross-domain event replay migration

## Cell Boundary Definition

Cell identifier:
- `cell-a`

Namespace convention:
- `of-consent-cell-a`
- `payments-initiation-cell-a`
- `platform-identity-cell-a` (runtime adapters only)
- `platform-eventing-cell-a` (runtime topic namespace only)

Routing labels:
- `cell=cell-a`
- `domain=open-finance|payments|platform`
- `criticality=tier0|tier1`

## Ownership Boundary (Data at Rest)

Within pilot cell data plane:
- Consent domain store (cell-scoped schema/instance)
- Payment initiation store (cell-scoped schema/instance)
- Cell-scoped Redis cache
- Cell event topic namespace

Out of cell (control plane only):
- Identity admin and realm configuration APIs
- CI/CD and policy distribution controllers

Rule:
- No synchronous business operation may cross cell boundaries.
- Cross-cell data propagation must be asynchronous and contract-bound.

## Dependency Boundary Matrix

| Dependency | Type | Boundary Rule | Enforcement |
|---|---|---|---|
| Keycloak token introspection/validation | Tier-0 | Runtime calls from cell workloads via mesh policy only | Strict mTLS + timeout/circuit policies |
| Redis cache | Tier-1 | Cell-local cache usage only for pilot traffic | Gateway degraded-mode and retry limits |
| Kafka/Event Bus | Tier-1 | Produce/consume within cell topic namespace | Contract checks + lag alerts |
| OpenAPI contracts | Governance | Runtime behavior must match published contracts | Contract tests in CI |
| Async event contracts | Governance | Events must conform to declared schema | Async contract validation in CI |

## Blast Radius Guardrails

Containment objective:
- Any single-AZ outage inside `cell-a` does not trigger synchronous failure in non-pilot domains.

Allowed impact:
- Controlled degradation in pilot APIs within defined SLO error budget.

Blocked impact:
- Cross-domain cascading synchronous timeout storms.
- Unauthorized fallback to bypass mesh sidecar traffic.

## Required Runtime Controls

1. Service mesh strict mTLS in pilot namespaces.
2. Deny-by-default authorization policy.
3. Namespace NetworkPolicy to block sidecar bypass routes.
4. Dependency timeouts, retries, and outlier detection policy for identity and cache dependencies.
5. Trace ID propagation and structured logs for all ingress/egress paths.

## Exit Criteria for Boundary Sign-off

1. Pilot namespaces deployed with strict policy controls.
2. Contract suite passes for consent/payment/payee verification APIs.
3. Three failure drills executed with documented containment evidence.
4. Architecture board signs off boundary compliance for Cell B planning.
