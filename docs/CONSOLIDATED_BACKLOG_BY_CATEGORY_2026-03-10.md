# Consolidated Backlog by Category (Single Planning View)

Date Baseline: 2026-03-10
Last Synced: 2026-08-03
Source of truth: `docs/GENERAL_BACKLOG.md`

## Purpose

This document provides a category-based planning view of the enterprise backlog for architecture, security, platform, delivery, and resilience streams.

## Priorities

- P0: Critical security/compliance and production stability blockers
- P1: High-value enablers
- P2: Optimization and maturity uplift
- P3: Deferred exploration

## Category Board

### 1) Identity, AAA, and Security Controls

| Category | Priority | Epic | Stories |
|---|---|---|---|
| Identity and AAA | P0 | EP-001 Central AAA Platform | ST-001, ST-002, ST-003 |
| DPoP and FAPI | P0 | EP-002 DPoP Enforcement | ST-004, ST-005, ST-006 |
| Zero Trust Runtime | P0 | EP-003 Mesh Zero-Trust Baseline | ST-007, ST-008, ST-009, ST-021 |
| Distributed AuthZ | P1 | EP-004 Distributed AuthZ Agents | ST-010, ST-011 |

### 2) Observability, DevSecOps, and Supply Chain

| Category | Priority | Epic | Stories |
|---|---|---|---|
| Observability Baseline | P1 | EP-005 Observability Baseline | ST-012, ST-013, ST-034 |
| CI/CD Governance | P1 | EP-006 CI/CD Security Gates | ST-014, ST-015, ST-022 |
| Release and Rollout Safety | P1 | EP-010 Advanced Resilience (delivery subset) | ST-023, ST-024, ST-025 |

### 3) Architecture Hygiene and Contracts

| Category | Priority | Epic | Stories |
|---|---|---|---|
| Repository Hygiene | P1 | EP-007 Repository Hygiene | ST-016, ST-017 |
| Contract/Test Modernization | P2 | EP-008 Contract and Test Modernization | ST-018 |
| API Runtime Governance | P1 | EP-012 API Runtime Governance | ST-029, ST-030, ST-031 |

### 4) IaC, GitOps, and Platform Reliability

| Category | Priority | Epic | Stories |
|---|---|---|---|
| IaC Standardization | P1 | EP-011 IaC and GitOps Standardization | ST-026, ST-027, ST-028 |
| Dependency and Runtime Resilience | P0/P1 | EP-010 Advanced Resilience (runtime subset) | ST-032, ST-033 |

### 5) Compliance and Data Contract Hardening

| Category | Priority | Epic | Stories |
|---|---|---|---|
| Compliance Throughput and Control | P0 | EP-013 Compliance and Data Contract Hardening | ST-035, ST-036 |

### 6) Blast Radius and Cell-Based Resilience (New)

| Category | Priority | Epic | Stories |
|---|---|---|---|
| Critical Service Blast Radius Governance | P0 | EP-014 Blast Radius and Cell Architecture | ST-037, ST-038 |
| Cell-Based Multi-AZ Pilot | P0/P1 | EP-014 Blast Radius and Cell Architecture | ST-039, ST-040, ST-041, ST-042 |

### 7) Open Finance Event Integration Industrialization

| Category | Priority | Epic | Stories |
|---|---|---|---|
| Connector and Contract Governance | P0 | EP-015 Open Finance Event Integration Industrialization | ST-043, ST-045, ST-046 |
| Kafka Resource and Command Rollout | P0/P1 | EP-015 Open Finance Event Integration Industrialization | ST-044, ST-047, ST-051 |
| Projection and Legacy CDC Integration | P1 | EP-015 Open Finance Event Integration Industrialization | ST-048, ST-049 |
| Eventing Observability and Recovery | P1 | EP-015 Open Finance Event Integration Industrialization | ST-050, ST-052 |
| Bounded-Context Decisions | P0 | EP-015 Open Finance Event Integration Industrialization | ST-053, ST-054 |

## Added in This Sync (2026-08-03)

- EP-015: Open Finance Event Integration Industrialization.
- ST-043 through ST-052: Connector, Kafka, CDC bridge, DLT, observability and recovery delivery.
- ST-053 and ST-054: Remittance and Product Lead bounded-context ADRs.
- ADM closure, transition backlog and retrospective:
  - `docs/enterprisearchitecture/project-management/OPEN_FINANCE_ADM_CYCLE_CLOSURE_2026-08-03.md`
  - `docs/enterprisearchitecture/project-management/OPEN_FINANCE_ADM_TRANSITION_BACKLOG_2026-08-03.md`
  - `docs/enterprisearchitecture/project-management/OPEN_FINANCE_ADM_RETROSPECTIVE_2026-08-03.md`

## Newly Added in This Sync (2026-03-19)

- EP-014: Blast Radius and Cell Architecture
- ST-037: Adopt/enforce service criticality and blast-radius standard
- ST-038: Complete Tier-0/Tier-1 blast-radius register with RTO/RPO/SLO ownership
- ST-039: First cell-based pilot across multi-AZ runtime (Open Finance consent + payment path)
- ST-040: Cell-aware traffic routing and no synchronous cross-cell business calls
- ST-041: Controlled failure drills (IdP degradation, Kafka lag, AZ loss)
- ST-042: Target-state control-plane/data-plane ADR and incremental cell rollout plan
- ST-039 execution drill artifact pack:
  - `docs/operations/ST-039_DRILL_A_IDENTITY_DEGRADATION_RUNBOOK.md`
  - `docs/operations/ST-039_DRILL_B_EVENT_LAG_RUNBOOK.md`
  - `docs/operations/ST-039_DRILL_C_AZ_DISRUPTION_RUNBOOK.md`
  - `docs/operations/ST-039_DRILL_EVIDENCE_TEMPLATE.md`
  - Local execution evidence:
    - `docs/operations/evidence/st039/ST039-DRILL-A-20260319T094837Z.md`
    - `docs/operations/evidence/st039/ST039-DRILL-B-20260319T094917Z.md`
    - `docs/operations/evidence/st039/ST039-DRILL-C-20260319T094923Z.md`
    - `docs/operations/ST-039_LOCAL_EXECUTION_LOG_2026-03-19.md`

## Linked Standards and Registers

- `docs/enterprisearchitecture/architecture-design/SERVICE_CRITICALITY_BLAST_RADIUS_STANDARD.md`
- `docs/enterprisearchitecture/project-management/CRITICAL_SERVICES_BLAST_RADIUS_REGISTER.md`

## Governance

1. Any update to epic/story scope must be reflected in `docs/GENERAL_BACKLOG.md` first.
2. This consolidated file must be synchronized after major backlog changes.
3. New P0/P1 items require owner team and acceptance criteria before entering active sprint planning.
