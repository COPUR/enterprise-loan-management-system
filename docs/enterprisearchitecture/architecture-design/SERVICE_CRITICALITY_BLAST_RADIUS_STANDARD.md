# Service Criticality and Blast Radius Standard

## 1. Purpose

This standard defines how to classify service criticality, quantify blast radius, and document resilience controls in a consistent enterprise format.

Scope:
- Open Finance, Lending, Payments, Risk/Compliance, Customer and Platform services
- Runtime dependencies (identity, service mesh, event streaming, cache, database)
- Production incident response and architecture governance reviews

## 2. Reference Frameworks

This standard aligns with the following industry practices:
- TOGAF architecture governance and traceability
- SRE service level objectives (SLO), error budgets, and dependency risk management
- ISO 22301 business continuity concepts (RTO/RPO driven design)
- NIST incident response principles for containment and recovery
- Cloud reliability guidance for multi-AZ and fault-isolated workloads

## 3. Definitions

- Blast Radius: Maximum business and technical scope impacted by a single service or dependency failure.
- Criticality Tier: Importance class of a service based on operational and regulatory impact.
- Cell: Isolated runtime slice containing all components needed to serve a bounded subset of traffic.
- Shared Control Plane: Centralized control services (policy, identity admin, deployment control).
- Distributed Data Plane: Per-cell runtime execution (traffic, state, processing).

## 4. Criticality Tier Model

| Tier | Description | Typical Impact | Default SLO Target |
|---|---|---|---|
| Tier-0 | Systemic critical service | Platform-wide outage, regulatory exposure, payment interruption | 99.99%+ |
| Tier-1 | Business-critical domain service | High-value capability outage for a major stream | 99.95% |
| Tier-2 | Important supporting service | Partial degradation with acceptable manual fallback | 99.9% |
| Tier-3 | Non-critical utility service | Minimal customer impact | Best effort |

## 5. Blast Radius Scoring Method

Each service is scored on five dimensions (0-5):
- Customer Impact (CI)
- Financial/Revenue Impact (FI)
- Regulatory/Compliance Impact (RI)
- Data Integrity Impact (DI)
- Recovery Complexity (RC)

Composite score:

`Blast Radius Score = CI + FI + RI + DI + RC` (0 to 25)

Interpretation:
- 20-25: Extreme (Tier-0 candidate)
- 15-19: High (Tier-1 candidate)
- 8-14: Medium (Tier-2 candidate)
- 0-7: Low (Tier-3 candidate)

## 6. Mandatory Documentation Template (Per Service)

Each critical service record must include:

1. Service Identity
- Service name
- Bounded context
- Owning squad
- Repository

2. Dependency Topology
- Upstream callers
- Downstream dependencies
- Shared platform dependencies

3. Failure Modes
- Hard down
- Partial degradation (latency, error spikes)
- Data consistency lag
- Security policy failure

4. Impact Assessment
- Tier classification
- Blast radius score with dimension breakdown
- Most affected business capabilities

5. Recovery and Guardrails
- RTO, RPO, and SLO
- Degradation strategy (fail-open/fail-closed by endpoint class)
- Circuit breaker, retry and timeout profile
- Runbook and on-call owner

6. Verification Evidence
- Load test evidence
- Chaos/failure injection evidence
- Disaster recovery drill evidence

## 7. Current Most Critical Services (Initial Baseline)

| Service | Context | Initial Tier | Why Critical |
|---|---|---:|---|
| fintechbankx-platform-identity-iam-keycloak-ldap | Platform | Tier-0 | AuthN/AuthZ break cascades to most protected APIs |
| fintechbankx-platform-mesh-security-service-mesh | Platform | Tier-0 | East-west policy/mTLS failure can partition or expose traffic |
| fintechbankx-platform-event-streaming-kafka | Platform | Tier-0 | Cross-domain async backlogs impact settlement, audit, and state sync |
| fintechbankx-openfinance-consent-auth-service | Open Finance | Tier-1 | Consent and authorization path for data/payment APIs |
| fintechbankx-lendingpayments-payment-orchestration-initiation-settlement | Payments | Tier-1 | Core money movement and settlement lifecycle |
| fintechbankx-riskcompliance-risk-decisioning-core | Risk | Tier-1 | Regulated decision path for critical workflows |
| fintechbankx-riskcompliance-compliance-evidence-core | Compliance | Tier-1 | Liability and evidence posture across regulated actions |
| fintechbankx-platform-observability-sre-operations | Platform | Tier-1 | Low observability increases MTTR across all domains |

## 8. Enterprise Architecture Recommendation: Cell-Based, Multi-AZ Design

### 8.1 Why Cell-Based Architecture

A cell-based architecture reduces systemic blast radius by isolating failure domains. Instead of one global runtime mesh, traffic and state are segmented into autonomous cells.

Expected outcomes:
- Fault containment by cell
- Controlled deployments by cell
- Faster rollback and incident recovery
- Better compliance segmentation and operational ownership

### 8.2 Cell Design Principles

- One cell is a full runtime slice: ingress, service mesh data plane, domain services, cache, data stores, and event topics scoped to the cell.
- Cells are independent for runtime traffic and state transitions.
- Control plane remains centralized but hardened (identity administration, policy distribution, deployment orchestration).
- No synchronous cross-cell calls for business-critical paths.
- Cross-cell communication only via asynchronous, versioned events.

### 8.3 Multi-AZ Strategy (DoorDash-Style Fault Isolation Pattern)

Adopt a model inspired by large-scale cell operators:
- Deploy each cell across at least three availability zones.
- Keep quorum-based infrastructure (datastores, Kafka brokers, service mesh control components) AZ-aware.
- Route traffic with cell affinity and health-based failover.
- Evacuate one cell without platform-wide outage.

### 8.4 Identity and Security in a Cell Model

- Keep IAM/IdP control plane centralized.
- Deploy local validation and policy enforcement close to the workload (gateway, sidecar, authz policy engine).
- Enforce strict mTLS inside each cell.
- Restrict policy propagation blast via staged rollout (cell canary then global).

## 9. Target-State Topology (Recommended)

- Global Edge Layer:
  - API gateway and global traffic manager
  - Cell routing policy by tenant/region/workload class

- Shared Control Plane:
  - Keycloak and LDAP federation
  - CI/CD policy engine
  - Observability control services

- Cell Data Plane (repeated per cell):
  - Open Finance and domain services
  - Redis and DB instances scoped to cell
  - Kafka topics/namespaces scoped to cell
  - Service mesh sidecars and local policy enforcement

Reference diagram:
- `docs/puml/service-mesh/cell-based-multi-az-reference-architecture.puml`

## 10. Implementation Roadmap

Phase 1 (0-30 days):
- Complete tiering and blast-radius register for all critical services
- Define RTO/RPO/SLO baseline and owner per Tier-0/Tier-1 service
- Add blast-radius review gate to architecture board cadence

Phase 2 (30-60 days):
- Pilot one production-like cell for Open Finance + Consent + Payment path
- Enforce strict mTLS and dependency timeout matrix in pilot cell
- Run failure drills (identity degradation, Kafka lag, AZ loss)

Phase 3 (60-120 days):
- Expand to multiple cells with cell-aware traffic routing
- Introduce per-cell release strategy and canary policy
- Publish monthly blast-radius and resilience scorecard

## 11. Governance and Review Cadence

- Monthly architecture review: criticality and blast radius deltas
- Quarterly disaster recovery simulation by cell
- Change advisory requirement: any Tier-0 dependency change needs explicit rollback proof

## 12. Acceptance Criteria

This standard is considered adopted when:
- All Tier-0 and Tier-1 services have completed records using the template
- Cell pilot demonstrates fault containment during controlled failure drills
- Multi-AZ failover objectives are verified with evidence
- Architecture board signs off on production rollout readiness
