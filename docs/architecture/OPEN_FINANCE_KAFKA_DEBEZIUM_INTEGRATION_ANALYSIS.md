# Open Finance Kafka and Debezium Integration Analysis

Status: Target integration decision and implementation backlog

Owner: Open Finance Architecture Governance

Last reviewed: 2026-08-03

## 1. Decision

Kafka and Debezium are the standard asynchronous integration path for the Open Finance provider, but they are not the universal transport for every interaction.

- Use a synchronous FAPI API when the caller needs an immediate authorization, validation, verification, quote, or read response.
- Use a local PostgreSQL transaction and outbox for every state change that must produce a durable fact or command.
- Use Debezium to capture committed outbox inserts from WAL. No use case waits for Debezium or Kafka before committing its local transaction.
- Use Kafka provider topics for immutable facts and compacted state, and command topics for intent addressed to exactly one owning capability.
- Use an inbox and idempotent business transaction for every state-changing consumer.
- Use a dedicated integration service for complex legacy translation. SMTs perform deterministic contract projection, routing, header promotion and PII enforcement, not business orchestration or database joins.
- Never expose arbitrary aggregate-table CDC as the external Open Finance contract.

This analysis extends the UC001-UC015 mapping in `OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md` and the reliability/security controls in `OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md`.

## 2. Current Implementation Findings

### 2.1 Implemented foundation

| Capability | Current evidence | Assessment |
|---|---|---|
| Payment outbox CDC | `infrastructure/kafka-connect/connectors/open-finance-outbox-postgres.json` | Implemented baseline for Payment Initiation facts |
| Consent outbox CDC | `services/openfinance-consent-authorization-service/deploy/debezium-connector.json` | Implemented service-specific connector pattern |
| PostgreSQL logical decoding | `pgoutput`, durable slot/publication, filtered outbox table | Correct for committed WAL capture |
| Contract ACL | `OpenFinanceContractPiiTransform` before EventRouter | Correct place for deterministic candidate validation and renaming |
| Event routing | Debezium `EventRouter` using aggregate key and approved headers | Correct outbox routing pattern |
| Privacy enforcement | `OpenFinancePiiMasking` after EventRouter, schema validation, salted hash/masking | Correct fail-closed Kafka-wire boundary |
| Delivery semantics | Producer acknowledgements, idempotent producer, durable connector offsets | At-least-once; duplicates remain expected after recovery |
| Payment retry/DLT | Primary command plus 1m, 15m, 2h and DLT topics | Implemented local baseline |

### 2.2 Material gaps

1. Only Payment and Consent have concrete Debezium connector definitions. The other event-producing bounded contexts do not yet have service-owned connectors.
2. The topic bootstrap currently provisions payment, consent and one account-data topic; it does not represent the 18-service target topology.
3. The root connector is statically bound to one payment contract and schema. It cannot safely validate unrelated domain contracts.
4. Connector configuration is not generated or validated from the repository topology, so slots, publications, tables, contracts and topics can drift.
5. Legacy core-banking, insurance and exchange-house ingestion has no explicit raw-CDC-to-canonical translation deployment.
6. Retry/DLT operations, quotas, ACLs, retention, compaction and replay controls are not yet defined for every command-owning service.
7. WAL growth budgets, replication-slot lag alerts and automated publication reconciliation are not yet service-specific.
8. Kubernetes/OpenShift connector deployment and secret references are not yet complete for every service database.

## 3. Use-Case Integration Matrix

`Outbox CDC` means Debezium captures the service's own dedicated outbox table. It never means publishing a business table as the public event contract.

| UC | Primary interaction | Kafka role | Outbox CDC role | Do not use Kafka/Debezium for |
|---|---|---|---|---|
| UC001 Personal Financial Management | Synchronous consent-filtered reads from local projection/cache | Compacted account, balance and transaction facts rebuild projections | Capture canonical source/projection lifecycle facts where this service is a producer | Serving each GET request or checking consent at request time |
| UC002 Business Financial Management | Synchronous corporate reads with entitlement checks | Compacted business account, liquidity and transaction facts | Capture canonical business-data facts and projection-control changes | Maker-checker authorization or live query response |
| UC003 Confirmation of Payee | Synchronous verification API for customer journey latency | Optional verification command for deferred providers; immutable result/audit fact | Capture the committed verification decision and evidence reference | Blocking the immediate response when the provider supports a synchronous directory API |
| UC004 Banking Metadata | Synchronous metadata reads | Compacted party, beneficiary, mandate and product-metadata facts | Capture canonical metadata changes from the owning adapter/service | Publishing raw source table layouts |
| UC005 Corporate Treasury Data | Synchronous treasury projection reads | Compacted virtual-account, sweep-arrangement, balance and FX-arrangement facts | Capture canonical treasury state changes | Executing a sweep merely because a balance fact was replayed |
| UC006 Single/Future/International Payments | Synchronous validate-and-accept transaction | Payment-execution command; payment accepted, status, settled, failed and refunded facts | Capture initiation and execution outboxes independently | Waiting for Kafka to acknowledge the API transaction |
| UC007 Variable Recurring Payments | Synchronous mandate creation/change; scheduled execution is asynchronous | Mandate facts and due-payment execution commands | Capture mandate/schedule changes and resulting execution facts | Treating a replayed mandate fact as permission to debit |
| UC008 Corporate/Bulk Payments | Synchronous batch acceptance and file validation status | Partitioned item/batch execution commands and lifecycle facts | Capture batch aggregate, item state and reconciliation facts | Placing a large payment file in a Kafka record; use controlled object storage plus digest/reference |
| UC009 Insurance Data Sharing | Synchronous consent-filtered policy reads | Compacted policy/coverage state and immutable claim/payment facts | Capture canonical insurer outbox facts or translated source changes | Applying customer consent solely in an SMT; query-time authorization remains mandatory |
| UC010 Insurance Quote Initiation | Synchronous quote when pricing is immediate; asynchronous workflow otherwise | Underwriting commands and quote/offer/policy facts | Capture quote aggregate transitions and policy initiation facts | Long-running underwriting on an HTTP request thread |
| UC011 FX and Remittance | Synchronous price/quote request and rate-lock validation | Quote accepted, deal, transfer and settlement commands/facts | Capture committed quote/deal transitions; remittance connector follows pending boundary ADR | Streaming market ticks through Debezium or waiting on Kafka for a live price |
| UC012 Dynamic Account Opening | Synchronous journey commands with asynchronous long-running status | KYC, screening, evidence and core-account commands; onboarding facts | Capture onboarding process-manager state and milestones | Distributed ACID across onboarding, compliance and core banking |
| UC013 Request to Pay | Synchronous request creation/response | Request facts, expiry commands and accepted payment commands | Capture request aggregate transitions and correlation identifiers | Executing payment directly from a replayed request fact |
| UC014 Products Data | Synchronous catalogue search; lead submission is a state change | Compacted product facts; lead commands/facts after boundary ADR | Capture catalogue changes and, if approved, lead aggregate transitions | Using Debezium for third-party product APIs that do not expose a database |
| UC015 ATM Data | Synchronous location/status search | Compacted ATM state, capability and availability facts | Capture ATM directory updates from an owned database or canonical ingestion adapter | Assuming compacted state is live without a freshness timestamp and stale-data policy |

## 4. Integration Profiles

### 4.1 Profile A: Transactional command workflow

Applies to Payments, Recurring Payments, Bulk Payments, Request to Pay, asynchronous Insurance Quotes, Dynamic Onboarding, FX deal execution and future Remittance execution.

```mermaid
sequenceDiagram
    participant C as TPP or Client
    participant A as API Service
    participant P as Service PostgreSQL
    participant D as Debezium
    participant K as Kafka
    participant W as Owning Worker
    participant I as Worker PostgreSQL

    C->>A: FAPI command plus idempotency key
    A->>P: Aggregate + result + outbox in one transaction
    P-->>A: Commit
    A-->>C: Accepted with resource/status URI
    P-->>D: Committed outbox WAL
    D->>K: Contracted command or fact
    K->>W: At-least-once delivery
    W->>I: Inbox claim + business mutation + outbox
    I-->>D: Committed result fact
```

The API remains available during Kafka/Connect outages until the PostgreSQL WAL safety budget is exhausted. Operations must alert long before that limit.

### 4.2 Profile B: Kafka-fed read projection

Applies to Personal Financial Data, Business Financial Data, Banking Metadata, Insurance Data, Open Products and ATM Directory.

Provider/source facts are keyed by the stable domain identity and consumed into a service-owned projection. PostgreSQL stores control state and inbox claims; MongoDB or PostgreSQL stores the rebuildable projection; Redis is cache-aside only. GET requests never call Kafka and never depend on connector health.

State topics use `cleanup.policy=compact` with explicit tombstone semantics. Immutable transaction, consent, claim and payment facts use time-based retention plus the approved audit archive.

### 4.3 Profile C: Synchronous decision plus asynchronous fact

Applies to Confirmation of Payee, live FX quotes and immediate insurance quotes.

The synchronous API or ACL adapter supplies the low-latency answer. The service commits the decision/quote and outbox atomically, then Debezium publishes the immutable result for audit, analytics, downstream workflows and reconciliation. Kafka does not sit between the API and the immediate decision provider unless the service contract explicitly allows an asynchronous response.

### 4.4 Profile D: Legacy/source CDC bridge

Direct database CDC is allowed only for an approved source-system migration or provider adapter:

```mermaid
flowchart LR
    SOURCE["Legacy source database"] --> RAWDBZ["Restricted source Debezium connector"]
    RAWDBZ --> RAW["Private raw CDC topic"]
    RAW --> ACL["Stateful integration ACL service"]
    ACL --> LOCAL["Canonical adapter aggregate + outbox"]
    LOCAL --> OUTDBZ["Canonical outbox Debezium connector"]
    OUTDBZ --> SMT["Contract, EventRouter, PII SMT chain"]
    SMT --> FACT["Approved provider fact topic"]
```

Raw CDC topics are not consumer contracts. They use separate encryption, ACLs, retention and identities, and are inaccessible to ordinary domain consumers. The integration ACL resolves source joins, code mappings and business meaning before writing a canonical aggregate/outbox. Stateless SMTs remain the final fail-closed policy boundary, not the primary domain translator.

## 5. Connector Deployment Model

### 5.1 Isolation unit

Use one logical Debezium connector per service database, or per service-owned schema when several schemas temporarily share a physical cluster. Each connector has:

- A unique connector name, topic prefix, replication slot and publication.
- A table allow-list containing only that service's outbox.
- A least-privilege replication principal and TLS secret.
- Approved contract names/versions and schema resources for that service only.
- A fixed route-value allow-list so aggregate data cannot inject arbitrary topic names.
- Service-specific lag, error, throughput and WAL-budget alerts.
- A documented snapshot/recovery policy and audited offset reset procedure.

A PostgreSQL connector has one active capture task for its replication slot. High availability comes from the distributed Kafka Connect worker cluster restarting that connector task on another worker, not from two connectors reading the same slot concurrently.

### 5.2 SMT order

The approved ordered chain remains:

1. `OpenFinanceContractPiiTransform`: validate the schema-based outbox candidate, remove forbidden fields, perform approved renames and first-pass masking.
2. Debezium `EventRouter`: extract payload and key, route to the approved topic, and promote event, correlation, causation, tenant, classification and trace fields to Kafka headers.
3. `OpenFinancePiiMasking`: apply classification policy, salted hashing/masking and final JSON Schema validation.

`errors.tolerance=none` is required for the canonical pipeline. A malformed or unclassified event stops publication and alerts operations rather than reaching Kafka. Connector isolation prevents one domain poison event from blocking all Open Finance domains.

### 5.3 Delivery semantics

The platform guarantees at-least-once delivery from outbox to consumer. It does not claim global exactly-once effects.

- Debezium can replay records after connector/worker recovery.
- Consumers deduplicate by `(event_id, consumer_group)` in PostgreSQL.
- Kafka producer idempotence reduces broker retries but does not remove consumer idempotency requirements.
- External provider calls propagate the event/command idempotency key.
- Offset resets, DLT replay and raw-topic replay are privileged, approved and audited operations.

## 6. Topic Families

| Family | Examples | Policy |
|---|---|---|
| Immutable provider facts | `openfinance.provider.payment.v1`, `openfinance.provider.consent.v1`, `openfinance.provider.payee-verification.v1` | `delete` retention plus audit archive |
| Latest-state provider facts | `openfinance.provider.personal-data.v1`, `openfinance.provider.products.v1`, `openfinance.provider.atm.v1` | `compact`, tombstones and freshness metadata |
| Owned commands | `openfinance.command.payment-execution.v1`, `openfinance.command.insurance-underwriting.v1` | One owning consumer group, bounded retention |
| Retry commands | `<command>.retry.1m`, `<command>.retry.15m`, optional approved long delay | Non-blocking retry, same key/headers/contract |
| Dead letters | `<command>.dlt` | Restricted access, encrypted payload, stacktrace/error headers, audited replay/discard |
| Raw source CDC | `internal.cdc.<source>.<table>.v1` | Private integration-only ACL, short retention, never external contract |

Topic creation moves from a local shell list to reviewed GitOps/Strimzi or equivalent definitions before production. Production uses replication factor at least 3 and `min.insync.replicas=2`; local development may use 1.

## 7. Security and Privacy Boundaries

Kafka Connect SMTs can enforce producer-side classification, field removal, deterministic masking/hashing and schema shape. They cannot decide whether a TPP currently has customer consent because there is no request subject at CDC time.

Authorization is therefore layered:

1. The application validates participant, subject, tenant, purpose, scope, resource ownership and consent before mutation or read.
2. The outbox payload contains the minimum approved external data.
3. The SMT chain fails closed before the Kafka wire.
4. Kafka mTLS/SASL identities and topic/group ACLs restrict transport access.
5. Consumers revalidate purpose and enforce their own data-handling policy.
6. Query services enforce current consent on every response, including after projection rebuild.

PII must not appear in connector error logs, raw DLT logs, metrics labels, topic names, keys or trace baggage. Salt material is injected from an external secret store and is never embedded in connector JSON or Kubernetes manifests.

## 8. Failure and Capacity Controls

| Failure | Expected behavior | Mandatory control |
|---|---|---|
| Kafka unavailable | API commits continue; outbox/WAL backlog grows | WAL bytes/time budget, replication-slot alert and broker recovery runbook |
| Connect worker unavailable | Connector task restarts on another worker | At least two workers across zones, externalized config/offset topics |
| Connector poison event | That service's canonical publication stops | Per-service connector isolation, page and restricted remediation procedure |
| Consumer unavailable | Topic lag grows without producer failure | Lag SLO, autoscaling, partition capacity and replay test |
| Duplicate delivery | Inbox conflict becomes successful no-op | Unique event/group key and race-condition integration test |
| Redis unavailable | Read falls back to projection store; write path unaffected | Bounded timeout, circuit breaker and cache stampede control |
| PostgreSQL WAL pressure | Database availability becomes threatened | Slot-lag hard limit, disk alert, tested emergency connector recovery |
| Schema incompatibility | Publication fails before Kafka | CI compatibility gate, fail-closed SMT and controlled contract rollout |

## 9. Delivery Plan

| Priority | Work item | Completion evidence |
|---|---|---|
| P0 | Define a connector contract template per service database | Unique slot/publication, table allow-list, secret refs, transforms and alerts rendered for Kubernetes/OpenShift |
| P0 | Generate topic/ACL/retention definitions from service and event catalogues | All fact, command, retry and DLT resources validated in CI and GitOps |
| P0 | Add route-value and contract allow-lists | Unknown aggregate type, contract or classification fails before Kafka |
| P0 | Implement Payment and Consent connector tests in Testcontainers | Commit, rollback, Kafka outage, connector restart and duplicate recovery proven |
| P1 | Add connectors for Payment Execution, Recurring, Bulk, Request to Pay and Onboarding | Commands/facts flow through outbox; consumer inbox race tests pass |
| P1 | Add projection ingestion for Personal, Business, Metadata, Insurance, Products and ATM | Replay rebuild, compaction/tombstone and cache-loss tests pass |
| P1 | Build approved legacy CDC bridge | Raw topics isolated; stateful ACL writes canonical outbox; reconciliation report passes |
| P1 | Add connector and WAL observability | Source lag, queue usage, errors, slot bytes/time and outbox-to-Kafka p99 dashboards/alerts |
| P1 | Implement DLT Management API and privileged replay | Search, inspect, replay and discard actions are authorized and audited |
| P2 | Execute broker/Connect/DB disaster-recovery drills | Offset/slot recovery, duplicate handling and audit reconciliation evidence accepted |

The Remittance and Product Lead connector/topic designs remain blocked on their bounded-context ADRs. No new repository or production topic is provisioned from this analysis alone.

## 10. References

- [UAE Open Finance Standards v2.0 use cases](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225825/Open+Finance+Banking+Insurance+and+FX+Houses+included+within+Standards+v2.0)
- [Debezium Outbox Event Router](https://debezium.io/documentation/reference/stable/transformations/outbox-event-router.html)
- [Debezium PostgreSQL connector](https://debezium.io/documentation/reference/stable/connectors/postgresql.html)
- [Apache Kafka Connect documentation](https://kafka.apache.org/documentation/#connect)
- `docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md`
- `docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md`
- `docs/architecture/OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md`
