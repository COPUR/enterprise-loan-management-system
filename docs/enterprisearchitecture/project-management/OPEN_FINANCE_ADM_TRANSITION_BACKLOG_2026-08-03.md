# Open Finance ADM Transition Backlog

Cycle: `ADM-OPF-2026-08-03-01`

Status: Architecture-baselined backlog; pending formal planning acceptance; implementation not started

Backlog owner: Architecture Governance

Last reviewed: 2026-08-03

## 1. Objective

This backlog converts the completed UAE Open Finance use-case, DDD microservice, Git organization, and Kafka/Debezium architecture work into governed implementation increments. It is the detailed source for enterprise epic `EP-015` and stories `ST-043` through `ST-054`.

The backlog does not authorize source extraction, production topics, production credentials, data migration, traffic cutover, or retirement of the monorepo.

## 2. Prioritization Rules

- `P0`: Required to preserve atomicity, privacy, contract integrity, or production governance.
- `P1`: Required for scalable service rollout and operational readiness.
- `Ready`: Architecture context, owner, dependencies and acceptance evidence are sufficient for implementation planning; it does not mean the Definition of Ready or a production gate has passed.
- `Backlog`: A dependency or approved design decision is still required.
- Story points are relative planning estimates and must be recalibrated by the accountable team before sprint commitment.

## 3. Epic

| ID | Priority | Name | Estimate | Accountable team | Outcome |
|---|---|---|---:|---|---|
| EP-015 | P0/P1 | Open Finance Event Integration Industrialization | 98 SP | `architecture-governance` | Production-governed, service-isolated Kafka/Debezium integration for the approved Open Finance topology |

## 4. Story Backlog

| ID | Priority | Status | Story | SP | Accountable team | Wave | Dependencies |
|---|---|---|---|---:|---|---:|---|
| ST-043 | P0 | Ready | Define and generate one Debezium connector contract per service database/schema | 8 | `platform-runtime` | 0 | None |
| ST-044 | P0 | Backlog | Generate Kafka topics, ACLs, quotas, retention, retry and DLT resources through GitOps | 8 | `platform-devsecops` | 0 | ST-043 |
| ST-045 | P0 | Ready | Enforce route-value, contract-version, classification and schema allow-lists before Kafka | 5 | `architecture-governance` | 0 | None |
| ST-046 | P0 | Backlog | Prove Payment and Consent outbox CDC atomicity, outage and duplicate recovery with Testcontainers | 8 | `open-finance-payments` | 1 | ST-043, ST-045 |
| ST-047 | P1 | Backlog | Roll out outbox connectors and inbox/retry flows to command-owning services | 13 | `open-finance-payments` | 1 | ST-043, ST-044, ST-045, ST-046 |
| ST-048 | P1 | Backlog | Implement Kafka-fed compacted projections for data, metadata, insurance, product and ATM services | 13 | `open-finance-data` | 2 | ST-043, ST-044, ST-045 |
| ST-049 | P1 | Backlog | Implement the restricted legacy CDC bridge and stateful canonical ACL service | 13 | `platform-runtime` | 4 | ST-043, ST-044, ST-045, ST-053 |
| ST-050 | P1 | Backlog | Add connector, consumer-lag, outbox latency and WAL-budget observability | 8 | `platform-runtime` | 0 | ST-043 |
| ST-051 | P1 | Backlog | Implement the privileged DLT Management API with audited replay/discard | 8 | `platform-runtime` | 1 | ST-044, ST-047 |
| ST-052 | P1 | Backlog | Execute Kafka, Connect, slot/offset and duplicate-recovery disaster drills | 8 | `platform-devsecops` | 5 | ST-047, ST-048, ST-049, ST-050, ST-051 |
| ST-053 | P0 | Ready | Approve the FX versus Remittance bounded-context ADR | 3 | `architecture-governance` | 0 | None |
| ST-054 | P0 | Ready | Approve the Product Catalogue versus Product Lead bounded-context ADR | 3 | `architecture-governance` | 0 | None |

## 5. Acceptance Evidence

### ST-043 Connector contract generator

- A manifest drives connector name, database/schema, outbox table, slot, publication, topic prefix, contract resources and secret references.
- Duplicate slots/publications and cross-service table access fail validation.
- Kubernetes and OpenShift connector resources render without embedded credentials.
- Payment and Consent configurations are generated without semantic regression.

### ST-044 Kafka resource generation

- Every fact, command, retry and DLT topic has an owner, key, partitions, retention/compaction, classification, producer ACL and consumer-group ACL.
- Production defaults require replication factor at least 3 and `min.insync.replicas=2`.
- GitOps drift and unauthorized topic creation fail CI.

### ST-045 Contract and route controls

- Unknown aggregate route, contract name/version, classification, required field or schema fails before Kafka serialization.
- PII masking/hashing tests cover nested objects, arrays, missing classification and malformed payloads.
- Trace, correlation, causation, tenant and idempotency headers are preserved.

### ST-046 CDC reliability proof

- Aggregate and outbox commit/rollback are proven in PostgreSQL Testcontainers.
- Kafka unavailable, Connect restart, offset recovery and final-batch replay are tested.
- Duplicate consumer races result in one business mutation and successful no-op duplicates.
- Outbox-to-Kafka reconciliation proves no committed event is silently lost.

### ST-047 Command-service rollout

- Payment Execution, Recurring, Bulk, Request to Pay, Onboarding and approved asynchronous quote/deal flows use service-owned outbox/inbox boundaries.
- Retry/DLT behavior, partition keys, external idempotency and poison-message handling are proven.
- Kafka/Connect/Redis remain outside mutation readiness.

### ST-048 Projection rollout

- Personal, Business, Metadata, Insurance, Products and ATM projections rebuild from approved facts.
- Compaction, tombstones, replay, cache loss, consent revocation and stale-data behavior are tested.
- Query authorization is enforced at request time, not delegated to an SMT.

### ST-049 Legacy CDC bridge

- Raw CDC topics are private, short-lived and inaccessible to domain consumers.
- The stateful ACL resolves source semantics and writes a canonical aggregate/outbox.
- Source-to-canonical reconciliation, deletion semantics, replay and rollback are approved.

### ST-050 Observability

- Dashboards and alerts cover source lag, queue usage, connector errors, consumer lag, outbox-to-Kafka p99, slot bytes/time, WAL disk pressure and DLT growth.
- Every event path is traceable by event, correlation and trace identifiers without logging PII.

### ST-051 DLT operations

- Authorized support users can page, inspect, replay and discard DLT records.
- Raw payload access is purpose-restricted and every action produces immutable audit evidence.
- Replay preserves original identity/correlation headers and creates a replay audit identifier.

### ST-052 Disaster recovery

- Exercises restore Kafka/Connect availability, connector offsets or replication slots, and service processing without silent loss.
- Duplicate handling and source/outbox/topic/inbox reconciliation are evidenced.
- RTO/RPO, rollback and unresolved exceptions receive Architecture Board and SRE review.

### ST-053 and ST-054 boundary ADRs

- Each ADR compares aggregate lifecycle, vocabulary, data authority, security, scaling, failure isolation, contract ownership and migration impact.
- The approved decision updates the 18-service baseline only if a new bounded context is justified.
- Any repository addition is made through the topology manifest and governance workflow, not manually.

## 6. Transition Increments

| Increment | Scope | Entry gate | Exit gate |
|---|---|---|---|
| TI-0 Architecture decisions | ST-043, ST-045, ST-053, ST-054 | ADM cycle closure accepted | Connector contract and both ADRs approved |
| TI-1 Payment/Consent proof | ST-044, ST-046, ST-050 | TI-0 complete | Atomicity, failure and telemetry evidence accepted |
| TI-2 Command workflows | ST-047, ST-051 | TI-1 complete | Service-isolated commands, retries and DLT operations proven |
| TI-3 Data projections and legacy bridge | ST-048, ST-049 | TI-1 complete; relevant ADR approved | Replay, reconciliation, consent and raw-CDC isolation proven |
| TI-4 Recovery and cutover readiness | ST-052 | TI-2 and TI-3 complete | DR evidence accepted; service-specific cutover gates may advance individually |

## 7. Definition of Ready

1. One accountable team and named product/architecture approver are assigned.
2. Acceptance evidence and test strategy are linked.
3. Security, privacy, data-retention and regulatory impacts are classified.
4. Dependencies, contracts, migration and rollback are explicit.
5. Required GitHub plan, branch rules, 2FA and security controls are available.

## 8. Definition of Done

1. Code, contract, policy, deployment and runbook changes are reviewed together.
2. Unit, integration, contract, security, failure and performance gates pass with at least 85 percent line and branch coverage for changed business code.
3. Kubernetes and OpenShift resources pass restricted-runtime and resilience validation.
4. Architecture evidence and GitHub Project status are updated.
5. No service advances beyond `Not Started` without its own shadow, reconciliation, rollback and approval evidence.

## 9. External Blockers

- Upgrade `fintechbankx` from GitHub Free to Team or Enterprise for required private-repository rulesets and code-security enforcement.
- Verify every organization member uses 2FA and enable the organization requirement.
- Assign primary and backup maintainers instead of relying on one bootstrap maintainer.
- Obtain formal human Architecture Board, Security, Data Protection and Operations approval before production implementation or cutover.
