# ST-039 Drill Evidence Template

## Document Control

- Evidence ID: `ST039-EVID-<YYYYMMDD>-<DRILL>-<ENV>`
- Drill: `A_IDENTITY_DEGRADATION | B_EVENT_LAG | C_AZ_DISRUPTION`
- Environment: `staging | preprod | prod-dr`
- Date (UTC):
- Run Owner:
- Approver (SRE/Architecture):

## 1. Scope and Objective

- Capability path tested:
- Cell under test:
- Fault injected:
- Expected containment boundary:

## 2. Baseline Before Injection

- Active release/version:
- Namespace health summary:
- Current request volume:
- SLO baseline snapshot links:
  - Latency p95:
  - Error rate:
  - Throughput:

## 3. Injection Details

- Injection start time (UTC):
- Injection end time (UTC):
- Mechanism used (for example, Istio fault policy, node drain, dependency throttle):
- Safety guardrails enabled:
- Rollback trigger criteria:

## 4. Observed Behavior

- Impacted services:
- Non-impacted services:
- Cross-cell impact detected (`Yes/No`):
- Synchronous cross-cell call detected (`Yes/No`):
- Fallback behavior observed:

## 5. Metrics and Logs Evidence

- Trace sample links:
- Dashboard snapshots:
- Alert timeline:
- Relevant log query references:
- Error budget consumed:

## 6. Recovery and Containment

- MTTD:
- MTTR:
- Recovery command sequence:
- Data consistency verification result:
- Containment result (`PASS/FAIL`):

## 7. Findings and Actions

- Root cause observations:
- Architecture risks discovered:
- Immediate remediation actions:
- Backlog story links created:

## 8. Sign-Off

- SRE lead:
- Domain owner:
- Enterprise architect:
- Date:
