# Critical Services Blast Radius Register

## 1. Purpose

This register is the operational baseline for the most critical services. It applies the enterprise blast-radius standard and is reviewed monthly.

Reference:
- ../architecture-design/SERVICE_CRITICALITY_BLAST_RADIUS_STANDARD.md

## 2. Initial Register (Baseline)

| Service | Tier | CI | FI | RI | DI | RC | Score | Primary Blast Domain | Primary Mitigations |
|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| fintechbankx-platform-identity-iam-keycloak-ldap | 0 | 5 | 5 | 5 | 4 | 4 | 23 | Platform-wide auth path | Token validation cache, key rotation runbook, dependency timeouts, active-active IdP plan |
| fintechbankx-platform-mesh-security-service-mesh | 0 | 5 | 4 | 5 | 4 | 4 | 22 | East-west service traffic | Strict mTLS policy testing, staged policy rollout, policy canary, fallback deny profile |
| fintechbankx-platform-event-streaming-kafka | 0 | 4 | 5 | 4 | 5 | 4 | 22 | Async workflows and read models | Per-topic SLO, lag alerts, partition planning, producer backpressure controls |
| fintechbankx-openfinance-consent-auth-service | 1 | 5 | 4 | 5 | 3 | 3 | 20 | Open Finance consent and token chain | Consent state cache strategy, strong token validation, revocation propagation checks |
| fintechbankx-lendingpayments-payment-orchestration-initiation-settlement | 1 | 5 | 5 | 5 | 5 | 4 | 24 | Money movement and settlement | Idempotency keys, saga compensations, settlement replay controls, circuit breakers |
| fintechbankx-riskcompliance-risk-decisioning-core | 1 | 4 | 4 | 5 | 4 | 4 | 21 | Regulated decision path | Timeouts and fallback mode policy, ruleset versioning, decision audit trail |
| fintechbankx-riskcompliance-compliance-evidence-core | 1 | 3 | 4 | 5 | 5 | 3 | 20 | Regulatory evidence and liability posture | Immutable logs, retention validation, archive retrieval drills |
| fintechbankx-platform-observability-sre-operations | 1 | 3 | 3 | 4 | 3 | 5 | 18 | Incident detection and MTTR | Golden signal coverage, trace propagation baseline, paging SLO |

## 3. Priority Actions

P0:
- Finalize Tier-0 runbooks with explicit failover and rollback evidence.
- Define strict dependency timeout and retry matrix for Tier-0 and Tier-1 services.

P1:
- Implement first cell-based pilot with multi-AZ topology for the critical Open Finance path.
- Add blast-radius score delta checks in architecture review templates.

P2:
- Add automated blast-radius evidence checks to CI/CD quality gates.
- Expand the register to all services and map to capability-level RTO/RPO targets.

## 4. Review Workflow

- Owner: Enterprise Architecture + SRE + domain squad owner
- Frequency: Monthly
- Inputs: Incident reports, SLO metrics, dependency changes, DR drills
- Outputs: Updated score, mitigation status, backlog actions, approval record
