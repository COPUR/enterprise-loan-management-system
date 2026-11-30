# Open Finance Provider Outbox and Anti-Corruption Layer HLD

Status: Implemented platform baseline; production approval requires the gates in Section 23

Owner: Open Finance Platform

Security owner: Information Security and Data Protection

Risk owner: Open Finance Technology Risk

Last updated: 2026-08-02

Decision scope: Banking, insurance, wealth, treasury, payment, and compliance integrations

## 1. Executive Summary

This document defines the high-level design for a regulated, event-driven Open Finance Provider (OPF). PostgreSQL is the single source of truth for business aggregates, durable idempotency, consumer inbox claims, and transactional outbox records. A business operation and its outbox event are committed in one local database transaction. The application does not publish directly to Kafka in that transaction.

Debezium reads committed outbox inserts from the PostgreSQL write-ahead log (WAL). Kafka Connect applies an ordered, fail-closed Anti-Corruption Layer (ACL) implemented as custom Single Message Transformations (SMTs). A pre-routing SMT validates the contract candidate, removes forbidden fields, performs first-pass masking, and renames internal fields. Debezium EventRouter then creates the provider record and headers; a post-routing SMT enforces classification-specific masking or salted hashing and validates the final JSON Schema before Kafka serialization.

Kafka carries two deliberately separate message classes:

- Provider topics contain facts that have already happened.
- Command topics contain an intent for one owning capability to process.

Redis accelerates cache-aside reads and retry spikes but is not authoritative and is never required to commit a financial transaction. Consumers provide effectively-once business effects over at-least-once transport by recording `(event_id, consumer_group)` in a PostgreSQL inbox in the same transaction as their business mutation.

The architecture provides:

- Atomic aggregate and event persistence without a database/Kafka dual-write.
- API availability during Kafka or Kafka Connect outages.
- At-least-once event delivery with no silent loss of committed outbox events.
- Stable, versioned external contracts independent of database schemas.
- PII minimization before data reaches the Kafka wire.
- Per-aggregate ordering, horizontal consumer scale, controlled retries, and DLT recovery.
- End-to-end correlation, evidence retention, and reproducible operational actions.

## 2. Scope

### 2.1 In scope

- Open Finance provider APIs and asynchronous integrations.
- Banking, insurance, wealth, corporate treasury, credit, fraud, and compliance events.
- PostgreSQL aggregate, idempotency, outbox, and inbox persistence.
- Debezium PostgreSQL CDC using `pgoutput` and a durable replication slot.
- Kafka Connect SMT contract enforcement, PII filtering, and event routing.
- Kafka provider, command, retry, compacted state, and dead-letter topics.
- Redis cache-aside acceleration.
- Schema governance, topic governance, auditability, observability, HA, DR, and migration.

### 2.2 Out of scope

- Kafka as a regulatory accounting ledger or system of record.
- Distributed ACID transactions across bounded contexts.
- Exactly-once end-to-end delivery claims.
- Raw database change topics exposed to downstream consumers.
- Authorization decisions based solely on an SMT.
- Model design for underwriting, fraud, credit, or actuarial scoring.
- Jurisdiction-specific retention periods; these are supplied by policy and configuration.

## 3. Regulatory and Design Principles

1. PostgreSQL is authoritative. Kafka and Redis are derived operational systems.
2. No financial use case writes to PostgreSQL and Kafka independently.
3. Every externally visible event has a stable event ID and contract version.
4. Data is minimized before Kafka serialization; fail-open privacy behavior is forbidden.
5. Consent, purpose, tenant, participant, and data classification are explicit context.
6. Transport is at-least-once; consumers must be idempotent.
7. Facts and commands are never mixed on the same topic.
8. Regulatory audit records are immutable and distinct from short-lived operational logs.
9. Redis is disposable and excluded from transaction correctness.
10. Privileged replay, discard, policy changes, and schema changes require traceable approval.

The design supports common regulatory expectations such as data minimization, purpose limitation, segregation of duties, least privilege, evidence preservation, and deterministic reconstruction. Legal interpretation remains the responsibility of the relevant compliance and privacy functions.

### 3.1 Non-functional requirements and control evidence

| Requirement | Architectural control | Primary evidence |
|---|---|---|
| Atomicity and reliability | Aggregate, durable idempotency result, and outbox insert share one PostgreSQL transaction | Transactional integration test and database transaction logs |
| Critical-path availability | No synchronous Kafka, Connect, Debezium, or Redis dependency is required for a committed mutation | Kafka/Connect/Redis outage tests and API SLO telemetry |
| At-least-once delivery | Durable WAL, replication slot, Kafka replication, stable event ID, and consumer inbox | LSN/offset monitoring, reconciliation report, duplicate-delivery test |
| Schema decoupling | Dedicated outbox payload, versioned JSON Schema, contract ACL SMT, and compatibility gate | Contract registry history, CI compatibility report, approved schema change record |
| Security and privacy | Consent/purpose validation, fail-closed SMT masking/filtering, workload identity, and Kafka ACLs | Wire inspection, policy-bundle hash, access review, security test results |
| Strict auditability | Correlation/causation headers, immutable business facts, privileged-action audit, and immutable evidence archive | Signed deployment provenance, audit-store records, replay/discard approvals |
| Scalability | Partitioned Kafka topics, horizontally scaled consumers, batched CDC, and cache-aside reads | Capacity test at 2x forecast peak and partition-skew analysis |
| Recoverability | PostgreSQL PITR, multi-AZ Kafka/Connect, bounded WAL retention, and tested replay procedures | DR exercise report, restore validation, reconciliation sign-off |

Control ownership is explicit: the capability owner owns event meaning, Data Protection owns field-release policy, Information Security owns identity and cryptographic controls, the platform team owns Kafka/Connect availability, and Technology Risk approves residual risk and production exceptions.

## 4. Logical Architecture

```mermaid
flowchart LR
    CLIENT["TPP, partner, or internal channel"] --> EDGE["API gateway and FAPI security"]
    EDGE --> APP["Independently deployed bounded-context services"]
    APP --> TX["Service-local PostgreSQL transaction"]
    TX --> AGG["Aggregate and idempotency tables"]
    TX --> OUTBOX["event_outbox"]
    OUTBOX --> WAL["PostgreSQL WAL and replication slot"]
    WAL --> DBZ["Debezium PostgreSQL connector"]
    DBZ --> CONTRACT["Contract ACL SMT"]
    CONTRACT --> ROUTER["Debezium EventRouter"]
    ROUTER --> PRIVACY["Classification and PII SMT"]
    PRIVACY --> FACTS["Provider fact topics"]
    FACTS --> CONSUMERS["Idempotent consumer groups"]
    CONSUMERS --> INBOX["event_inbox and business transaction"]
    CONSUMERS --> COMMANDS["Command topics"]
    COMMANDS --> RETRY["Delayed retry topics"]
    RETRY --> DLT["Restricted DLT"]
    CONSUMERS --> REDIS["Redis cache-aside read models"]
    AGG --> REDIS
    AGG --> AUDIT["Immutable regulatory audit store"]
    FACTS --> AUDIT
```

`APP` represents the 18 target business services, not one shared provider runtime. Each service owns its model, API/event contracts, database authority, outbox/inbox as applicable, security identity, SLO, and deployment lifecycle. The current provider is the strangler source for extraction; the authoritative inventory and migration order are defined in `docs/architecture/OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md`.

## 5. Trust Boundaries

| Boundary | Data entering | Required controls |
|---|---|---|
| External client to API edge | Commands, consent tokens, FAPI headers | OAuth 2.1/FAPI, mTLS or DPoP, request signing, rate limits, replay protection |
| Application to PostgreSQL | Full regulated business data | TLS, workload identity, least-privilege schema grants, encryption at rest |
| PostgreSQL WAL to Connect | Raw outbox candidate including internal fields | Dedicated replication user, TLS, isolated network, monitored slot |
| Connect SMT to Kafka | Sanitized external event contract | Fail-closed transformation, TLS, broker ACLs, schema policy |
| Kafka to consumers | Provider facts and commands | Consumer-group ACLs, purpose-based topic access, idempotency |
| Application to Redis | Bounded derived/cache data | TLS, authentication, TTL, hashed keys, no authoritative-only state |
| DLT to support tooling | Failed sanitized records or restricted raw poison pills | Separate ACL, short retention, encryption, audited four-eyes operations |

## 6. Component Responsibilities

### 6.1 Open Finance business services

- Authenticates and authorizes the participant and consent context.
- Validates domain invariants in aggregates.
- Acquires durable idempotency protection.
- Persists aggregate state, idempotency result, and outbox event atomically.
- Returns once PostgreSQL commits; it does not wait for Kafka.
- Never constructs or manages Debezium offsets.

### 6.2 PostgreSQL

- Stores authoritative aggregates and financial workflow state.
- Stores durable API idempotency results.
- Stores append-only outbox inserts until verified retention cleanup.
- Stores inbox claims with a unique consumer-group boundary.
- Supplies WAL required by Debezium.
- Provides point-in-time recovery and auditable transaction history.

### 6.3 Debezium and Kafka Connect

- Capture only the dedicated outbox table, not arbitrary business tables.
- Resume from durable LSN offsets after restart.
- Apply contract/privacy SMT before EventRouter and Kafka serialization.
- Route by aggregate type and promote operational metadata into Kafka headers.
- Stop on contract or privacy violations rather than publishing unsafe records.

### 6.4 Kafka

- Distributes immutable provider facts to independent consumer groups.
- Distributes commands to one owning worker group.
- Preserves per-key ordering within a partition.
- Retains events for bounded operational replay or compacts latest-state topics.
- Does not replace the accounting ledger or long-term regulatory archive.

### 6.5 Redis

- Caches completed idempotency results and read models.
- Absorbs repeated reads and retry spikes.
- Uses bounded TTLs and eviction-safe value designs.
- Falls back to PostgreSQL on misses or failures.
- Does not coordinate distributed transactions or retain the only copy of data.

### 6.6 Consumers

- Validate contract versions they support.
- Restore trace context from Kafka headers.
- Claim event IDs in their inbox before applying business effects.
- Commit inbox and business mutation in one local transaction.
- Commit the Kafka offset only after that database transaction succeeds.
- Route transient and permanent failures according to the retry policy.

## 7. Authoritative Data Model

### 7.1 Aggregate and idempotency tables

Each bounded context owns its aggregate tables. Payment initiation currently uses:

- `open_finance.payment_transaction`
- `open_finance.payment_idempotency`

The idempotency primary key is `(idempotency_key, tpp_id)`. A transaction-scoped PostgreSQL advisory lock derived from this tuple serializes concurrent first use. Redis may answer a hot read, but PostgreSQL remains the final authority.

### 7.2 Dedicated outbox table

```sql
CREATE TABLE open_finance.event_outbox (
    id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    aggregate_type VARCHAR(120) NOT NULL,
    aggregate_id VARCHAR(160) NOT NULL,
    event_type VARCHAR(160) NOT NULL,
    contract_name VARCHAR(200) NOT NULL,
    contract_version VARCHAR(32) NOT NULL,
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    tenant_id VARCHAR(120) NOT NULL,
    correlation_id VARCHAR(160) NOT NULL,
    causation_id VARCHAR(160),
    traceparent VARCHAR(160),
    data_classification VARCHAR(32) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
```

Design rules:

- `id` is generated once and becomes the external event ID.
- `idempotency_key` is the stable publication/deduplication identity promoted to consumers.
- `aggregate_id` is the Kafka key and ordering boundary.
- `contract_name` plus `contract_version` selects the public schema.
- `payload` is a public-contract candidate, not a row dump.
- Publication state is not updated in the table; Debezium offsets track CDC progress.
- Business code may insert but may not update outbox rows.
- Retention deletes are performed only after connector health and lag checks.

### 7.3 Consumer inbox

```sql
CREATE TABLE open_finance.event_inbox (
    event_id UUID NOT NULL,
    consumer_group VARCHAR(160) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (event_id, consumer_group)
);
```

The consumer uses `INSERT ... ON CONFLICT DO NOTHING`. A conflict is a successful no-op duplicate, not a processing error.

## 8. Atomic Command Processing

```mermaid
sequenceDiagram
    participant C as Client
    participant A as Application
    participant P as PostgreSQL
    participant R as Redis
    participant K as Kafka

    C->>A: Submit command plus idempotency key
    A->>P: Begin transaction and acquire advisory lock
    A->>R: Optional cache lookup
    alt Redis miss or unavailable
        A->>P: Read durable idempotency result
    end
    A->>P: Persist aggregate mutation
    A->>P: Insert event_outbox row
    A->>P: Persist durable idempotency result
    P-->>A: Commit all records atomically
    A-->>C: Accepted result
    A->>R: Best-effort cache update
    Note over A,K: No Kafka request exists in the database transaction
```

Rollback of any database statement rolls back the aggregate, idempotency result, and outbox event. A Kafka outage does not lengthen or reject the transaction because Kafka is absent from the critical path.

## 9. CDC and Publication Flow

```mermaid
sequenceDiagram
    participant P as PostgreSQL WAL
    participant D as Debezium
    participant A as Contract ACL SMT
    participant E as EventRouter
    participant M as Classification PII SMT
    participant K as Kafka

    P-->>D: Committed outbox insert
    D->>A: Schema-based Debezium record
    A->>A: Allow contract and shape public payload
    alt Contract candidate violation
        A--xD: DataException and task alert
    else Contract candidate accepted
        A->>E: Sanitized outbox record
        E->>E: Set event ID, key, route, and headers
        E->>M: Routed provider record
        M->>M: Enforce classification, PII policy, and JSON Schema
        alt Classification, PII, or schema violation
            M--xD: DataException and task alert
        else Approved wire contract
            M->>K: Publish with acks=all and idempotent producer
            K-->>D: Acknowledge
            D->>D: Advance source offset
        end
    end
```

Debezium may replay the final batch after abnormal recovery. This is expected at-least-once behavior. Consumers deduplicate by event ID.

## 10. External Event Contract

### 10.1 Envelope and headers

The Kafka key is `aggregate_id`. The value is the sanitized contract payload. The following metadata is promoted to native Kafka headers:

| Header | Purpose |
|---|---|
| `id` | Stable event identifier and deduplication key |
| `idempotencyKey` | Stable publication and downstream side-effect idempotency identity |
| `eventType` | Business fact name |
| `contractName` | External contract family |
| `contractVersion` | Schema version |
| `tenantId` | Tenant isolation context |
| `correlationId` | End-to-end request/workflow correlation |
| `causationId` | Event or command that caused this event |
| `traceparent` | W3C distributed tracing parent |
| `dataClassification` | Handling and access policy classification |

PII, credentials, access tokens, raw consent tokens, and secrets are forbidden in headers.

### 10.2 Contract governance

- JSON Schema is the current wire-contract authority.
- `additionalProperties: false` is used for strict public contracts where appropriate.
- Additive optional fields are backward-compatible.
- Removing fields, changing meaning, tightening validation, or changing type requires a major contract version.
- A major version uses a new contract version and, where compatibility cannot be maintained, a new topic version.
- Producers and consumers must pass compatibility tests before deployment.
- Database migrations and public event schemas are reviewed independently.

### 10.3 Anti-corruption boundary

Internal names, JPA entities, table layouts, and database types are not public contracts. The outbox payload is deliberately constructed from domain meaning. The SMT is a second enforcement boundary that converts internal candidate fields such as `debtorAccountId` into approved external fields such as `debtorAccountReference`.

## 11. SMT Privacy and Access-Control Design

### 11.1 Transformation order

The Connect chain is fixed:

1. `OpenFinanceContractPiiTransform`
2. Debezium `EventRouter`
3. `OpenFinancePiiMasking`
4. Kafka value conversion and broker publication

The first transform enforces the internal-to-external contract boundary before routing. EventRouter
promotes `data_classification` to the `dataClassification` record header. The second transform then
selects the classification-specific masking and salted-hash policy, validates the JSON Schema
contract, and sanitizes the payload before Kafka serialization and publication.

### 11.2 Contract enforcement

The custom SMT:

- Allows only configured `contract_name:contract_version` pairs.
- Requires configured public fields after transformation.
- Rejects malformed JSON, schemaless input, unsupported contracts, and missing metadata.
- Recursively processes nested objects and arrays.
- Throws `DataException` on policy failure.

The connector uses `errors.tolerance=none`. Contract or privacy failures stop the task and alert operations. The source offset does not silently skip unsafe data.

### 11.3 PII controls

The policy supports:

- Exclusion: remove fields that have no approved downstream purpose, such as internal participant identifiers.
- Masking: replace sensitive values with a fixed token such as `[REDACTED]`.
- Renaming: expose approved external terminology without leaking internal schema names.
- Validation: ensure the resulting event still satisfies the external contract.
- Classification policy lookup: select recursive field rules from the `dataClassification` header.
- Salted hashing: emit deterministic `sha256:<hex>` values using a secret salt supplied by a
  Kafka ConfigProvider; salts are never stored in connector JSON or exception messages.

Hashing is permitted only when a security-approved keyed algorithm and managed key are used. Unsalted hashes of predictable identifiers such as IBANs are not acceptable anonymization.

### 11.4 Access control responsibilities

SMTs enforce a deterministic data-release gate, not broker authentication or consumer identity authorization. The classification SMT denies records whose classification is missing or not explicitly allow-listed and applies the configured field policy for the accepted classification. Complete access control is layered:

1. The application validates consent, participant, purpose, and tenant before creating the event.
2. The SMT validates the approved contract and data classification before publication.
3. EventRouter routes data to the approved capability topic; separate classification topics may be configured where the data-access model requires broker-level isolation.
4. Kafka uses mTLS/SASL workload identity and topic/group ACLs.
5. Consumers enforce purpose and resource authorization before using data.
6. Audit services record access and privileged operational actions.

An SMT must not call a remote policy service per record. That would add an unavailable network dependency to publication and make replay nondeterministic. Policy bundles are versioned, reviewed, and deployed with the connector plugin.

| Enforcement point | Decision enforced | Failure behavior |
|---|---|---|
| Application authorization | Participant, tenant, consent, scope, purpose, and resource ownership | Reject command before state mutation |
| Contract ACL SMT | Allowed contract/version, required fields, exclusions, renames, and first-pass masking | Throw `DataException`; connector stops |
| Classification PII SMT | Allowed classification, recursive MASK/HASH rules, and JSON Schema validity | Throw `DataException`; no Kafka publication |
| Kafka authorization | Workload identity, topic read/write, and consumer-group access | Broker denies request and emits security telemetry |
| Consumer authorization | Permitted business use, current consent where required, and downstream resource access | Reject/quarantine without applying business effect |

### 11.5 Logging policy

- Connector message-content logging is disabled.
- Transformation exceptions identify contract and policy rule, not the rejected payload.
- Secrets are supplied by a ConfigProvider or workload secret store.
- Metrics use bounded labels and never use account, customer, policy, claim, or payment IDs as labels.

## 12. Topic Architecture

### 12.1 Naming

```text
openfinance.provider.<capability>.v<major>
openfinance.command.<capability>.v<major>
openfinance.command.<capability>.v<major>.retry.<delay>
openfinance.command.<capability>.v<major>.dlt
```

### 12.2 Topic catalogue

| Topic | Message class | Key | Cleanup policy | Default local retention |
|---|---|---|---|---|
| `openfinance.provider.payment.v1` | Immutable payment facts | Payment ID | `delete` | 7 days |
| `openfinance.provider.consent.v1` | Immutable consent facts | Consent ID | `delete` | 7 days |
| `openfinance.provider.account-data.v1` | Latest account state | Account reference | `compact` | Compacted |
| `openfinance.command.payment-execution.v1` | Payment execution intent | Payment ID | `delete` | 7 days |
| `.retry.1m` | First delayed retry | Payment ID | `delete` | 1 day |
| `.retry.15m` | Second delayed retry | Payment ID | `delete` | 2 days |
| `.retry.2h` | Final delayed retry | Payment ID | `delete` | 7 days |
| `.dlt` | Exhausted/permanent failure | Event ID | `delete` | 14 days |

Production topics use a minimum replication factor of 3 and `min.insync.replicas=2`. Local development uses replication factor 1 and is not an HA model.

### 12.3 Ordering and partitioning

- `aggregate_id` is the default message key.
- Kafka guarantees ordering only within a partition.
- A consumer must not process the same aggregate concurrently.
- Partition counts are capacity-tested and may be increased, never decreased in place.
- Cross-aggregate global ordering is not promised.

### 12.4 Facts versus commands

- A fact describes a committed state transition and can have many consumers.
- A command requests one owning capability to perform work.
- Commands carry an expiry and idempotency identity.
- Consumers never reinterpret a fact topic as a work queue.
- Process managers translate facts into commands using their own local transaction and outbox.

## 13. Consumer Reliability

```mermaid
sequenceDiagram
    participant K as Kafka
    participant C as Consumer
    participant P as PostgreSQL

    K->>C: Deliver event
    C->>P: Begin transaction
    C->>P: Insert inbox claim
    alt Claim already exists
        P-->>C: Conflict becomes no-op
        C->>P: Commit
    else First delivery
        C->>P: Apply business mutation
        C->>P: Insert any resulting outbox event
        C->>P: Commit inbox plus mutation
    end
    C->>K: Commit offset
```

Failure semantics:

- Crash before database commit: inbox and business mutation roll back; Kafka redelivers.
- Crash after database commit but before offset commit: Kafka redelivers; inbox makes it a no-op.
- Duplicate event from Debezium: inbox makes it a no-op for that consumer group.
- Different consumer group: processes independently as intended.

## 14. Retry, Poison Pills, and Dead Letters

### 14.1 Failure classification

| Failure | Action |
|---|---|
| Transient dependency or timeout | Delayed retry topic |
| Rate limit or temporary capacity | Retry with explicit due time and jitter |
| Business rejection | Persist explicit rejected outcome; do not retry blindly |
| Unsupported contract | Stop/quarantine consumer deployment and alert |
| Malformed bytes | Route raw bytes directly to restricted DLT |
| Exhausted retries | DLT with sanitized diagnostic metadata |

Consumers use `ErrorHandlingDeserializer` or an equivalent byte-level error handler so poison records do not loop before listener invocation. Malformed raw bytes bypass ordinary retry topics because they cannot become valid through time-based retry.

### 14.2 DLT controls

- DLT access is separated from normal consumer permissions.
- Raw poison-pill DLTs use stronger encryption and shorter retention.
- Stack traces remain in restricted logs; headers contain only a sanitized error code, exception class, and log correlation ID.
- Replay preserves the original event ID and is rate-limited.
- Replay or discard requires support authorization and, for regulated effects, four-eyes approval.
- Every view, replay, discard, and export is recorded in the regulatory audit trail.

## 15. Redis Cache-Aside Design

### 15.1 Eligible data

- Completed API idempotency responses.
- Consent and entitlement read decisions with short TTLs.
- Participant metadata.
- Read-optimized account, policy, product, and quote views.
- Rate-limit counters where conservative failure behavior is defined.

### 15.2 Prohibited data

- The only copy of an aggregate or financial decision.
- Outbox publication state.
- Consumer deduplication authority.
- Long-lived raw PII without specific approval.
- Distributed transaction locks required for correctness.

### 15.3 Failure behavior

- Cache miss: read PostgreSQL and repopulate Redis.
- Redis timeout: use a bounded timeout and fall back to PostgreSQL.
- Redis write failure: log a bounded metric and continue after durable commit.
- Stale read: invalidate by event or short TTL according to the business consistency requirement.
- Retry storm: PostgreSQL uniqueness/advisory locks remain the ultimate race control.

Keys containing participant idempotency data are SHA-256 derived so raw TPP and idempotency values are not visible in key names.

## 16. Cross-Vertical Open Finance Workflows

### 16.1 Dynamic insurance underwriting

Consented account and cash-flow facts update a purpose-bound underwriting read model. The pricing engine consumes only minimized attributes and records model version, ruleset version, consent reference, input event IDs, and decision provenance. Raw bank transaction narratives are not copied by default.

### 16.2 Parametric claims payout

An approved oracle fact produces `ClaimConditionMet`. The claims aggregate validates policy coverage and records `ClaimPayoutApproved`. A process manager emits `ExecuteClaimPayout` to the payment command topic. Payment execution remains idempotent and reports a payment fact back to the claims workflow.

### 16.3 SME credit and invoice finance

Banking and accounting facts update a time-bounded financial profile. Credit decisioning records data freshness, source, consent purpose, model/rule versions, and human overrides. The result is an immutable credit-decision fact, not an opaque cache value.

### 16.4 Corporate treasury sweeping

Compacted balance state drives a treasury optimizer. A threshold breach creates a proposed sweep requiring policy checks and, where configured, approval. Only then is an execution command emitted. Per-account keys preserve ordering and durable idempotency prevents repeated sweeps.

### 16.5 Anti-APP fraud and Confirmation of Payee

Payment submission first records `PaymentRequested`. Compliance consumes the fact and emits `PayeeScreeningCompleted`. A payment process manager records the decision and emits either `ExecutePayment` or `PaymentHeldForReview`. Compliance is not implemented as a synchronous Kafka call before the payment database commit.

### 16.6 Conditional payments and escrow

An escrow aggregate records funds reservation, condition evidence, expiry, release, and compensation. External logistics or oracle facts are inputs to the aggregate; they cannot directly release funds without policy validation and idempotent state transition.

## 17. Auditability and Evidence

Every regulated decision must be reconstructable from durable evidence:

- Actor/workload identity and tenant.
- Participant, consent reference, purpose, and legal-basis reference.
- Aggregate ID, event ID, correlation ID, causation ID, and trace context.
- Request hash and idempotency result.
- Contract and policy-bundle version.
- Model/ruleset version and decision reason codes where automated decisions apply.
- Previous and resulting business state or immutable state-transition evidence.
- Timestamp from an approved synchronized time source.
- Human approval, override, replay, or discard actions.

Operational Kafka retention is not the legal archive. Required facts and privileged actions are exported to an immutable, access-controlled audit store with retention lock, integrity verification, and jurisdiction-specific deletion or legal-hold processes.

Audit records must not become an uncontrolled PII lake. Access is purpose-limited, monitored, and periodically reviewed.

## 18. Security Architecture

### 18.1 Identity and transport

- FAPI-aligned client authentication and authorization at the API edge.
- mTLS or DPoP sender-constrained tokens according to channel policy.
- TLS with hostname validation for PostgreSQL, Redis, Kafka, and Connect traffic.
- SASL/mTLS workload identities for Kafka producers and consumers.
- Short-lived workload credentials from the platform secret manager.

### 18.2 Authorization

- Separate Kafka principals for Connect and each consumer/producer workload.
- Topic and consumer-group ACLs deny by default.
- Connect can write provider topics but cannot read arbitrary business topics.
- Consumers can read only approved topic/version/classification combinations.
- Database roles separate application DML, replication, migration, and operations.
- Break-glass access is time-bound, approved, recorded, and reviewed.

### 18.3 Data protection

- Encryption at rest for PostgreSQL, Kafka volumes, Redis where persistence is enabled, backups, and audit storage.
- PII masking/removal before Kafka publication.
- No secrets, tokens, or full payloads in logs and metrics.
- DLT and backup access follows the highest contained data classification.
- Cryptographic keys are rotated and managed outside application configuration.

### 18.4 Supply chain

- Connector and application artifacts are signed and accompanied by an SBOM.
- Dependencies and images are pinned, scanned, and promoted through controlled environments.
- SMT policy changes require code review by platform and security owners.
- Deployment provenance is retained with audit evidence.

## 19. Availability, Durability, and Disaster Recovery

### 19.1 Production topology

- PostgreSQL: multi-AZ primary/standby with synchronous or policy-approved replication and PITR backups.
- Kafka: at least three brokers across failure domains, replication factor 3, minimum ISR 2.
- Kafka Connect: at least two distributed workers across failure domains.
- Debezium PostgreSQL connector: one active task for one replication slot; worker failover provides HA.
- Redis: replicated/clustered service when cache availability is required, but no correctness dependency.
- Applications and consumers: multiple stateless instances with bounded pools and graceful rebalancing.

### 19.2 Failure matrix

| Failure | System behavior | Recovery requirement |
|---|---|---|
| Kafka unavailable | API commits continue; outbox/WAL backlog grows | Restore brokers before WAL safety limit |
| Connect unavailable | API commits continue; replication slot retains WAL | Restart/fail over worker from stored LSN |
| PostgreSQL primary unavailable | Mutating API fails closed | Promote approved standby; validate slot continuity |
| Redis unavailable | Reads fall back to PostgreSQL | Restore cache asynchronously |
| Broker loses leader | Producer waits for ISR/leader | Kafka elects replica; no unsafe ack downgrade |
| Consumer crashes | Kafka redelivers | Inbox suppresses duplicate effect |
| SMT policy violation | Connector task stops before unsafe publication | Alert, investigate, repair contract/policy |
| Replication slot lag exceeds threshold | WAL storage pressure | Scale/recover Connect; invoke controlled incident plan |

### 19.3 Recovery objectives

Final RPO/RTO values are set by business impact analysis. Initial engineering objectives are:

- PostgreSQL committed transaction RPO: zero within the synchronous HA boundary.
- Kafka operational event RPO: zero for acknowledged records with ISR policy satisfied.
- API availability objective: 99.95% excluding approved maintenance.
- Connector healthy publication p99: below 5 seconds.
- Connector recovery: no manual offset rewind in normal failover.

DR exercises must verify database restoration, replication-slot recreation/continuity, Kafka topic recovery, connector offset recovery, duplicate handling, and audit evidence reconciliation.

## 20. Performance and Scalability

- JDBC hot paths use prepared statements and bounded Hikari pools.
- The outbox is insert-only during normal operation and has no polling-status update contention.
- Indexes support aggregate ordering and retention cleanup without indexing the entire payload.
- Debezium starts with `max.batch.size=2048`, `max.queue.size=8192`, and a 100 ms poll interval.
- Connect producer overrides use `acks=all`, idempotence, LZ4, 64 KiB batches, and 5 ms linger.
- Consumers scale horizontally up to the partition count.
- Redis uses bounded values, TTLs, LFU-style eviction locally, and no wildcard scans.
- Backpressure is measured through oldest-event age, lag, pool saturation, and processing latency.
- Large outbox/inbox installations use time partitioning and verified partition removal.

Initial targets:

| Measure | Target |
|---|---|
| API p95 excluding external authorization | Less than 200 ms |
| Healthy outbox-to-Kafka p99 | Less than 5 seconds |
| Missing committed event IDs | Zero |
| Duplicate business effects | Zero after inbox deduplication |
| Redis command timeout | Less than database request timeout |
| Sustained capacity test | At least 2x forecast peak |

Targets are validated with representative payload size, partition skew, broker failure, and dependency latency. Increasing partitions does not fix a hot aggregate key.

## 21. Observability and Operations

### 21.1 Metrics

- PostgreSQL pool use, transaction latency, locks, deadlocks, WAL volume, and replica lag.
- Replication-slot retained WAL bytes and confirmed LSN.
- Debezium source lag, queue utilization, batch size, error count, and task state.
- Kafka broker ISR, under-replicated partitions, produce latency, and request errors.
- Consumer lag, oldest message age, throughput, retry rate, and DLT rate.
- Inbox duplicate rate and transaction failure rate.
- Redis hit, miss, timeout, error, memory, and eviction rates.
- Contract rejection and privacy-policy rejection counts without payload labels.

### 21.2 Tracing

Spring Boot 4 and the OpenTelemetry Micrometer bridge create or resume the API span. The request filter validates FAPI interaction, causation, tenant, and inbound W3C context for controlled correlation fields. The active span is serialized as `traceparent` in the outbox transaction and Debezium EventRouter promotes it to a Kafka record header. Spring Kafka listener observations extract the W3C header and create the consumer span on the virtual-thread listener executor.

Debezium capture time and Kafka queue time are represented as source-lag and queue-delay metrics. The design does not manufacture a Debezium span where no instrumented execution span exists.

### 21.3 Alerts

Page-worthy conditions include:

- Connector or task not `RUNNING`.
- Replication-slot WAL retention above warning/critical thresholds.
- No event publication while outbox inserts continue.
- Under-replicated provider or command topics.
- Oldest command/retry age beyond workflow SLO.
- Any contract/privacy SMT rejection.
- DLT arrival for a financial execution command.
- Sustained database-pool exhaustion or Redis fallback surge.

### 21.4 Reconciliation

Reconciliation combines committed outbox event IDs, connector offsets and source lag, Kafka offsets, transactional inbox claims, append-only DLT audit rows, and required audit-store ingestion. These populations are joined only through a defined event-lineage contract; raw row counts are not treated as proof of equality. Replay uses the original event ID and normal topic path. It never republishes by bypassing the outbox.

### 21.5 Local observability stack

- Prometheus scrapes Spring Actuator, PostgreSQL, Kafka lag, broker JMX, and Debezium JMX metrics.
- Alertmanager groups and inhibits local alerts; production supplies the approved on-call receiver from the secret store.
- OpenTelemetry Collector removes forbidden identity attributes before forwarding traces to Tempo.
- Spring Boot writes ECS JSON; Alloy ships container logs to Loki without promoting trace or financial identifiers to high-cardinality labels.
- Grafana provisions Prometheus, Tempo, and Loki with trace-to-log and log-to-trace links in the Open Finance unified dashboard.
- `docs/operations/OPEN_FINANCE_OBSERVABILITY_RUNBOOK.md` defines alert response, DLT triage, reconciliation queries, and production hardening.

## 22. Retention and Lifecycle

### 22.1 Outbox

CDC does not remove table rows. Cleanup runs only when:

- Connector and task are healthy.
- Replication-slot lag is within threshold.
- Rows are older than the approved safety horizon.
- Required audit/archive ingestion is confirmed.

Deletes are expected maintenance operations and EventRouter is configured to warn/skip non-insert operations. Cleanup never updates publication flags.

### 22.2 Inbox

Inbox retention must exceed Kafka replay retention plus the maximum incident-recovery interval. Removing a claim while the source event remains replayable can reapply a business effect.

### 22.3 Kafka

- Immutable facts and commands use time-based deletion.
- Latest-state topics use compaction and define tombstone behavior.
- DLT retention is short and risk-based.
- Legal retention is implemented in the immutable audit store, not by indefinitely retaining operational topics.

### 22.4 Redis

All entries have a bounded lifecycle unless specifically approved. Cache loss is recoverable from authoritative sources or event replay.

## 23. Testing and Production Gates

### 23.1 TDD and automated tests

- Domain tests for invariants without infrastructure.
- Application tests for port orchestration and transaction behavior.
- JDBC adapter tests for parameter mapping and conflict behavior.
- Testcontainers proof that aggregate and outbox commit or roll back together.
- Inbox tests for one claim per event and consumer group.
- Redis tests for hits, misses, expiry, and database fallback.
- SMT tests for masking, exclusion, nested arrays, malformed payloads, unsupported contracts, and fail-closed behavior.
- Architecture tests for hexagonal dependency boundaries.
- Contract compatibility tests against JSON Schema.

New security-critical integration code requires at least 85% line and branch coverage. The current SMT gate enforces both thresholds; the infrastructure module enforces at least 85% line coverage.

### 23.2 Required pre-production evidence

- Atomic commit and forced rollback pass against PostgreSQL.
- Kafka outage proves valid API database commits continue.
- Connect and broker restart produce no missing event IDs.
- Forced duplicate delivery produces one business effect.
- Wire-level inspection proves PII is masked/removed on provider topics.
- Poison-pill test reaches the restricted DLT without a retry loop.
- Replay and discard require approval and produce audit evidence.
- Schema compatibility gate passes for all supported consumers.
- Load test sustains 2x forecast peak with accepted p95/p99 and pool saturation.
- WAL exhaustion, Redis failure, broker failure, connector failure, and DR drills are signed off.
- Security review, threat model, dependency scan, image scan, and SBOM review pass.

Production approval is not inferred solely from unit-test coverage or a healthy local Compose stack.

## 24. Migration and Coexistence

1. Deploy aggregate, idempotency, outbox, and inbox schemas.
2. Deploy JDBC adapters behind `open-finance.persistence.mode=jdbc`.
3. Begin atomic aggregate/outbox writes while the connector remains stopped.
4. Start Debezium in shadow mode and validate count, ordering, headers, contracts, and PII policy.
5. Start consumers with inbox claims but business side effects disabled.
6. Compare new read models and decisions with the legacy path.
7. Enable one consumer group/capability at a time.
8. Monitor connector lag, duplicate rate, database contention, retries, and DLTs.
9. Retire legacy direct publication only after the coexistence exit criteria pass.
10. Add further banking and insurance contracts through the same governance process.

No migration phase introduces a database-plus-Kafka dual-write. During contract migration, old and new versions overlap for an approved period. Consumers declare supported versions, and rollback retains the previous producer/consumer path until compatibility evidence is complete.

## 25. Architectural Decision Records

### ADR-001: Use a transactional outbox instead of dual-writes

Status: Accepted

Context: A use case must persist authoritative state and emit an event. Independently writing PostgreSQL and Kafka creates failure windows: the database may commit while Kafka fails, or Kafka may accept an event while the database rolls back.

Decision: Persist the aggregate mutation, durable idempotency result, and dedicated outbox row in one PostgreSQL transaction. Publish asynchronously through CDC.

Alternatives rejected:

- Direct database then Kafka publish: permits committed state without an event.
- Kafka then database: permits an event for state that never committed.
- XA/two-phase commit: adds coordinator coupling, operational complexity, and poor availability across heterogeneous infrastructure.
- Best-effort retries from application memory: loses intent on process failure and complicates audit evidence.

Consequences:

- Kafka is removed from the transaction critical path.
- Delivery is at-least-once, so consumers require idempotency.
- WAL and outbox retention must be monitored.
- Event publication is asynchronous rather than immediate.

### ADR-002: Use Debezium CDC instead of application polling

Status: Accepted

Context: Outbox rows require reliable, low-latency publication without application-managed publication flags and polling contention.

Decision: Debezium captures committed inserts from PostgreSQL WAL using `pgoutput`, a dedicated publication, and a durable replication slot.

Alternatives rejected:

- Polling with `published_at`: creates scans, lock contention, race handling, and application-owned checkpoint logic.
- Database triggers that call external systems: add unavailable network work to database transactions.

Consequences:

- Connect/slot health becomes an operational responsibility.
- One PostgreSQL connector task reads one slot; HA comes from distributed worker failover.
- WAL disk capacity must cover the maximum connector outage objective.

### ADR-003: Use a dedicated outbox contract, not raw table CDC

Status: Accepted

Context: Raw row changes expose storage design and create accidental coupling to internal schema evolution.

Decision: Capture only `open_finance.event_outbox`. Business code constructs versioned, domain-meaningful payload candidates.

Alternatives rejected:

- Publish arbitrary aggregate-table CDC: leaks internal schemas and can expose PII unintentionally.
- Let every consumer translate raw rows: duplicates privacy logic and prevents centralized contract governance.

Consequences:

- Producers explicitly own public event meaning.
- Database refactoring can occur without changing public contracts.
- New contracts require schema and privacy review.

### ADR-004: Apply a fail-closed SMT Anti-Corruption Layer

Status: Accepted

Context: The record must be validated and minimized before it reaches Kafka. Database constraints alone cannot enforce the complete external message policy.

Decision: Run a contract ACL SMT before EventRouter and a classification-aware PII/schema SMT after routing but before serialization. Unsupported, malformed, or unapproved records stop publication.

Alternatives rejected:

- Consumer-side masking: PII has already reached Kafka and unauthorized storage.
- Fail-open transformation: can publish unreviewed fields during policy errors.
- Remote policy lookup per message: reduces availability and makes deterministic replay difficult.

Consequences:

- Bad contracts cause visible connector backpressure instead of unsafe publication.
- Policy bundles are deployment artifacts requiring controlled promotion.
- Kafka ACLs remain necessary; SMTs do not authenticate consumers.

### ADR-005: Separate facts from commands

Status: Accepted

Context: Broadcast facts and single-owner work queues have different semantics, retention, retry, and authorization needs.

Decision: Use `provider` topics for facts and `command` topics for intents. Process managers translate facts into commands through their own local outbox.

Consequences:

- Consumers can subscribe without changing core transaction boundaries.
- Commands have an owner, expiry, idempotency, and retry policy.
- Event replay cannot accidentally re-execute a command queue without explicit control.

### ADR-006: Use at-least-once transport with a durable inbox

Status: Accepted

Context: Debezium, Kafka, and consumer recovery can legitimately redeliver records.

Decision: Use stable event IDs and a unique PostgreSQL inbox claim per consumer group, committed with the business effect.

Alternatives rejected:

- Assume exactly-once end to end: external side effects and separate databases invalidate that guarantee.
- Redis-only deduplication: eviction or outage can reapply financial effects.

Consequences:

- Duplicate transport is normal and measurable.
- Inbox lifecycle must outlive replay lifecycle.
- External side effects require their own idempotency keys.

### ADR-007: Keep Redis outside correctness boundaries

Status: Accepted

Context: Open Finance reads and retries need low latency, but cache failure must not block or corrupt financial transactions.

Decision: Use Redis as cache-aside only. PostgreSQL remains authoritative for idempotency and business state.

Consequences:

- Redis can be flushed or rebuilt without data loss.
- Database capacity must support controlled cache-fallback traffic.
- Stampede protection and bounded timeouts are required.

### ADR-008: Propagate trace context through outbox headers

Status: Accepted

Context: Financial audits and incident response require correlation across API, CDC, Kafka, and consumers.

Decision: Persist validated W3C `traceparent`, correlation, causation, and tenant context in the outbox and promote them to Kafka headers.

Consequences:

- Consumers continue traces without parsing payloads.
- Headers are governed and may not contain PII or credentials.
- Trace systems supplement but do not replace regulatory audit evidence.

## 26. Implementation Mapping

| Design element | Repository artifact |
|---|---|
| HLD | `docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md` |
| Outbox migration | `open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance/V1__create_outbox.sql` |
| Payment, idempotency, and inbox migration | `open-finance-context/open-finance-infrastructure/src/main/resources/db/migration/openfinance/V2__create_payment_eventing_support.sql` |
| Outbox adapter | `TransactionalOutboxPaymentEventAdapter` |
| Durable idempotency | `JdbcPaymentIdempotencyAdapter` |
| Redis cache-aside | `RedisBackedPaymentIdempotencyAdapter` |
| Consumer inbox | `JdbcEventInbox` and `IdempotentKafkaMessageExecutor` |
| Trace capture | `OpenFinanceEventContextFilter` and `MdcOutboxEventMetadataProvider` |
| Privacy/ACL transform | `integration-context:kafka-connect-open-finance-smt` |
| Connector configuration | `infrastructure/kafka-connect/connectors/open-finance-outbox-postgres.json` |
| Topic provisioning | `infrastructure/kafka-connect/create-open-finance-topics.sh` |
| External schema | `contracts/events/open-finance/payment-submitted-v1.schema.json` |
| Local infrastructure | `docker-compose.open-finance-eventing.yml` |
| Mandatory DDD/eventing policy | `docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md` |
| Executable provider | `OpenFinanceProviderApplication` and `open-finance-provider.jar` |
| Kubernetes/OpenShift chart | `open-finance-context/open-finance-infrastructure/helm/open-finance-provider` |
| Platform deployment runbook | `docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md` |

## 27. Local Reference Deployment

```bash
./gradlew :integration-context:kafka-connect-open-finance-smt:clean \
  :integration-context:kafka-connect-open-finance-smt:jar \
  :integration-context:kafka-connect-open-finance-smt:check

docker compose -f docker-compose.open-finance-eventing.yml up -d
infrastructure/kafka-connect/register-open-finance-connector.sh
```

Default local endpoints:

- PostgreSQL: `localhost:55432`
- Redis: `localhost:56379`
- Kafka: `localhost:29092`
- Kafka Connect: `http://localhost:18083`

The local single-broker deployment demonstrates behavior and is not a production HA topology.

## 28. Kubernetes and OpenShift Deployment

The Payment Initiation bounded context is packaged as an independent Spring Boot provider. The shared Helm chart deploys provider replicas and distributed Connect workers to Kubernetes or OpenShift while retaining external ownership of PostgreSQL, Kafka, Redis, identity, secrets, and observability backends.

The deployment contract enforces non-root arbitrary-UID operation, read-only root filesystems, dropped capabilities, runtime-default seccomp, graceful shutdown, distinct health probes, zero-unavailable rolling updates, disruption budgets, topology spread, HPA, NetworkPolicy, TLS/SASL configuration, external secret references, and optional Ingress, Route, ServiceMonitor, and Strimzi topic adapters.

Application readiness depends on PostgreSQL, the transaction authority. Kafka, Connect, and Redis are deliberately excluded from the mutation-path readiness guarantee. The second Connect worker provides worker failover; the PostgreSQL source connector remains a single active task to preserve WAL ordering.

See `docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md` for build, secret, rollout, verification, rollback, and recovery procedures.

## 29. References

- [Open Finance Kafka and Debezium Integration Analysis](OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md)
- [Debezium Outbox Event Router](https://debezium.io/documentation/reference/stable/transformations/outbox-event-router.html)
- [Debezium PostgreSQL connector](https://debezium.io/documentation/reference/stable/connectors/postgresql.html)
- [Apache Kafka Connect configuration](https://kafka.apache.org/43/configuration/kafka-connect-configs/)
- [W3C Trace Context](https://www.w3.org/TR/trace-context/)
