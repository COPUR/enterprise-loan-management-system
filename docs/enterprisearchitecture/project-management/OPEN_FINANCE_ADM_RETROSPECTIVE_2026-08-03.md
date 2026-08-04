# Open Finance ADM Retrospective

Cycle: `ADM-OPF-2026-08-03-01`

Session date: 2026-08-03

Format: Evidence-based architecture working retrospective

Facilitator: Architecture Governance

## 1. Participation Record

This artifact represents the concerns of the following roles: Architecture Governance, Open Finance domain owners, Security Architecture, Data Protection/Compliance, Platform Runtime, DevSecOps, SRE and product ownership. It is a working-session record generated from repository and GitHub evidence; it does not claim that named human stakeholders attended or signed off.

Formal approvals are tracked in the ADM closure record.

## 2. Meeting Objective

1. Confirm what the ADM cycle actually completed.
2. Prevent architecture completion from being confused with production readiness.
3. Convert every unresolved finding into an owned backlog item.
4. Agree lessons and working rules for the transition cycle.
5. Decide whether the cycle can close without losing traceability.

## 3. Inputs Reviewed

- UAE Open Finance Standards v2.0 UC001-UC015 source pages.
- Use-case-to-microservice mapping and exact topology validation.
- 18-service DDD decomposition and 34-repository organization topology.
- Payment and Consent Debezium connector configurations.
- Current topic bootstrap and retry/DLT definitions.
- Outbox/ACL HLD and Kafka/Debezium integration analysis.
- GitHub Project, team, repository and governance audit evidence.
- Local test results: 34/34 validation tests passing, including the exact ADM backlog coverage test.

## 4. What Went Well

| Observation | Value retained |
|---|---|
| Regulatory source was read through its structured public API | Use-case scope is grounded in the published catalogue rather than memory |
| Use cases were separated from bounded contexts | The design avoided creating one microservice per catalogue row |
| UC001-UC015 primary ownership became machine-validated | Missing, duplicate and unknown regulatory IDs now fail governance |
| Repository topology was provisioned and reconciled idempotently | Administrative state is repeatable and auditable |
| Synchronous and asynchronous interactions were distinguished | Kafka is not forced into CoP, live quote or read critical paths |
| Outbox, Debezium, Kafka and inbox responsibilities are explicit | Dual writes and unsupported exactly-once claims are avoided |
| PII enforcement is layered | Application authorization, SMT fail-closed controls and broker ACLs are not conflated |
| Production cutover gates stayed at `Not Started` | Documentation progress did not silently move authority or data |

## 5. What Did Not Go Well

| Observation | Impact | Corrective action |
|---|---|---|
| Existing TOGAF index shifted phase letters and included a non-standard Phase I | Governance artifacts could attach to the wrong ADM gate | Correct the index to Preliminary and Phases A-H |
| The 18-service target preceded an explicit regulatory traceability field | Service ownership could drift from standards use cases | Retain `standardsUseCases` validation and CI test |
| Payment and Consent were the only concrete connector definitions | Target architecture appeared more implemented than it was | EP-015 and ST-043-ST-052 |
| Topic bootstrap represented only a narrow local slice | Retention, compaction, ACL and DLT coverage was incomplete | ST-044 |
| Remittance and Product Lead semantics were hidden in broader use cases | Aggregate/data authority could become ambiguous | ST-053 and ST-054 |
| GitHub Free and unenforced 2FA were discovered as hard control limits | Production rulesets and code-security enforcement remain blocked | Organization-owner external action |
| No human stakeholder approval was available in the evidence stream | The cycle cannot claim organizational or regulatory sign-off | Keep closure conditional and record approval matrix |

## 6. Root-Cause Review

### Connector rollout gap

1. Why are only two connectors concrete? Initial work proved the pattern on Payment and Consent.
2. Why did the pattern not scale automatically? Connector settings are handwritten and contract-specific.
3. Why is handwritten rollout risky? Slots, publications, contracts, route values, secrets and topics can drift.
4. Why was drift not prevented? The topology manifest governed repositories but not connector/topic resources.
5. Root action: generate and validate connector and Kafka resources from governed service/event metadata before wider rollout.

### Boundary ambiguity

1. Why are Remittance and Product Leads ambiguous? The regulatory use cases combine related customer journeys.
2. Why can they not be assigned by endpoint alone? Their aggregates, consistency, retention and failure lifecycles differ from FX quotes and catalogue reads.
3. Root action: approve bounded-context ADRs before repository or production-topic creation.

## 7. Decisions Made

1. Close the architecture cycle conditionally and open a transition implementation cycle.
2. Retain the 18-service baseline until ST-053 and ST-054 are approved.
3. Create EP-015 with ST-043-ST-054 as the sole new integration backlog for this cycle.
4. Use service-isolated Debezium connectors; do not use one multi-domain poison-event blast radius.
5. Keep raw legacy CDC on private integration topics behind a stateful ACL.
6. Keep stateless SMTs as final contract/privacy enforcement, not business translators.
7. Do not advance any cutover gate based only on documentation, repository creation or connector scaffolding.

## 8. Start, Stop, Continue

### Start

- Generate connector, topic, ACL and alert resources from governed metadata.
- Record source version/date and run standards-drift reviews.
- Require a failure-mode and replay test before any event path is called production-ready.
- Assign one accountable team and named human approver to every P0/P1 story.

### Stop

- Calling an API use case a microservice without aggregate analysis.
- Treating raw database CDC, Redis or a compacted topic as business authority.
- Claiming exactly-once external effects from Kafka producer settings.
- Treating an SMT as a substitute for consent or purpose authorization.
- Creating repositories or topics before boundary and ownership decisions are approved.

### Continue

- TDD for validators and fail-closed policy paths.
- Aggregate/outbox atomicity and inbox race testing.
- Facts/commands separation and stable partition keys.
- Explicit production blockers and `Not Started` cutover gates.
- Short evidence-backed architecture documents linked to machine-readable governance.

## 9. Actions

| Action | Backlog link | Accountable team | Verification |
|---|---|---|---|
| Correct ADM phase labels | Cycle closure change | `architecture-governance` | Enterprise architecture index uses Preliminary and A-H |
| Industrialize connectors | ST-043 | `platform-runtime` | Generated resources and drift tests |
| Industrialize Kafka governance | ST-044 | `platform-devsecops` | GitOps topic/ACL/retention validation |
| Harden route/contract privacy gate | ST-045 | `architecture-governance` | Negative tests fail before Kafka |
| Prove Payment/Consent recovery | ST-046 | `open-finance-payments` | Testcontainers evidence |
| Resolve bounded-context changes | ST-053, ST-054 | `architecture-governance` | Approved ADRs |
| Assign formal approvers and GitHub control owners | External closure gate | Organization/Architecture owners | Approval record and due dates updated |

## 10. Retrospective Outcome

The evidence pack, architecture decisions and backlog are internally consistent. The architecture work may close and the implementation transition may begin at TI-0 after planning acceptance. Production implementation and cutover remain blocked by the explicit technical, governance and human-approval gates in the cycle closure record.
