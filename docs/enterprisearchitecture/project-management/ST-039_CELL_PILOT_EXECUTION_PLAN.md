# ST-039 Execution Plan: Cell-Based Multi-AZ Pilot

## Objective

Execute the first production-like cell pilot for the critical Open Finance path (consent + payment initiation) with fault-isolation boundaries and measurable blast-radius reduction.

Story reference:
- ST-039 (EP-014) in `docs/GENERAL_BACKLOG.md`

## Scope

In scope:
- Open Finance consent authorization path
- Payment initiation and settlement dependency chain
- Tier-0/Tier-1 shared dependencies for the selected path:
  - IAM/IdP token validation
  - Service mesh data-plane policy
  - Event streaming dependency
  - Redis cache dependency

Out of scope:
- Full multi-cell migration of all domains
- Multi-region active-active rollout
- Non-critical utility services

## Pilot Topology

- Region: single region, three availability zones
- Cell A: pilot cell for selected Open Finance path
- Shared control plane remains centralized:
  - IAM/Keycloak control APIs
  - policy distribution control
  - CI/CD control and release orchestration
- Data plane resources are cell-scoped:
  - namespace, cache, database schema/instance, event namespace

Reference architecture:
- `docs/puml/service-mesh/cell-based-multi-az-reference-architecture.puml`

## Entry Criteria

1. Blast radius register approved for pilot services.
2. RTO/RPO/SLO targets defined and signed by EA + SRE + squad owners.
3. Strict mTLS and baseline dependency resilience policy enabled for pilot namespaces.
4. Rollback runbook validated in non-production.

## Work Breakdown

### Phase 1: Foundation Hardening (Week 1)

- Define cell boundary and dependency matrix.
- Configure cell-scoped namespaces and routing labels.
- Enable strict mTLS and deny-by-default baseline for cell traffic.
- Validate policy and identity propagation behavior in pre-prod.

Deliverables:
- Cell boundary map
- Namespace and policy manifests
- Dependency resilience matrix (pilot slice)

### Phase 2: Runtime Slice Migration (Week 2)

- Move consent and payment path runtime to Cell A data plane.
- Configure cache and database dependencies as cell-scoped.
- Enable async-only cross-cell communication policy checks.
- Execute smoke and contract tests for the migrated slice.

Deliverables:
- Cell A deployment manifests
- Runtime dependency conformance evidence
- Updated API and event contract verification logs

### Phase 3: Failure Drills and Evidence (Week 3)

- Drill A: IAM validation latency/degradation.
- Drill B: event stream lag and recovery.
- Drill C: single AZ disruption in pilot cell.
- Measure containment (no uncontrolled cross-cell blast effects).

Deliverables:
- Drill reports with timeline and MTTR
- Containment evidence with impacted capability map
- Corrective actions and hardening backlog
- Standardized drill procedures and evidence format:
  - `docs/operations/ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md`
  - `docs/operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md`
  - `docs/operations/ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md`
  - `docs/operations/ST-039_DRILL_EVIDENCE_TEMPLATE.md`

## Acceptance Criteria

1. Pilot path traffic is isolated to Cell A data plane in normal operation.
2. No synchronous cross-cell business calls are detected for pilot scope.
3. At least three failure drills completed with documented containment evidence.
4. SLO and recovery objectives are met or have approved remediation plans.
5. Architecture board approves readiness for Cell B rollout planning.

## Risks and Mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Control-plane policy drift | Runtime instability | Staged policy rollout and canary verification |
| Hidden cross-cell sync dependencies | Containment failure | Runtime route validation + contract gate |
| Cache outage behavior mismatch | Request storm / degraded UX | Degraded-mode policy and throttling controls |
| Event backlog saturation | Data freshness lag | Producer backpressure + lag alert thresholds |

## Ownership

- Primary owner: Enterprise Architecture + SRE
- Execution squads:
  - Open Finance squad (consent path)
  - Payments squad (initiation path)
  - Platform squads (mesh, identity, eventing)

## Tracking and Reporting

- Weekly checkpoint in architecture governance board.
- Evidence artifacts published under:
  - `docs/enterprisearchitecture/implementation-development/transformation/outputs/`
- Closure requires signed validation by EA, SRE, and domain owners.
