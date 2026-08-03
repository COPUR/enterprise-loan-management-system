# Open Finance DDD and Eventing Principles

Status: Mandatory architecture policy

Owner: Open Finance Architecture

Applies to: Open Finance provider APIs, commands, events, consumers, connectors, and deployment artifacts

Last updated: 2026-08-02

## 1. Purpose

These principles specialize the repository's hexagonal architecture, DDD, security, and Kubernetes decisions for Open Finance. They are implementation rules, not aspirations. A change that violates a rule must fail an automated gate or carry a time-bounded Architecture Review Board exception.

## 2. Strategic DDD

### 2.1 Bounded contexts

Each bounded context owns its language, model, API contract, event contracts, database schema, and operational SLO. A deployable may initially host more than one capability during migration, but no capability may directly access another context's tables or persistence entities.

The target context map is implemented as 18 independently deployable business services. Capability packages may be co-hosted only during an approved strangler migration:

| Bounded context | Authority | Integration style |
|---|---|---|
| Payment Initiation | Payment instruction lifecycle and execution intent | Provider facts and payment execution commands |
| Payment Execution | Core-banking execution workflow and result | Commands in, execution facts out |
| Account Information | Consented account and transaction views | Provider facts and cache-aside projections |
| Consent Management | Consent grant, scope, purpose, and revocation | Consent facts and synchronous authorization checks |
| Payee Verification | Confirmation-of-payee result | Request command and immutable result fact |
| Fraud and Risk | Risk assessment and fraud decision | Commands in, decision facts out |
| Compliance | Screening, KYC, AML, and sanctions decisions | Commands in, auditable decision facts out |
| Business Financial Data | Corporate account, balance, transaction, and treasury views | Provider facts, cache-aside projections, and idempotent sweep commands |
| Banking Metadata | Parties, standing orders, and transaction metadata | Compacted state facts and read projections |
| ATM Directory | ATM location, capability, and availability | Compacted directory facts |
| Open Products | Public product catalogue | Compacted catalogue facts |
| Bulk Payments | Batch and payment-item lifecycle | Batch facts and execution commands |
| Recurring Payments | Mandates, schedules, limits, and VRP | Mandate facts and scheduled commands |
| Request to Pay | Request, response, expiry, and settlement intent | Request facts and payment commands |
| Foreign Exchange | Quote, rate lock, expiry, and conversion | Quote facts and conversion commands |
| Insurance Data | Consented policy, premium, and claim views | Provider facts and cache-aside projections |
| Insurance Quotes | Quote, underwriting decision, premium, and offer | Underwriting commands and quote facts |
| Dynamic Onboarding | Applicant, evidence, verification, and account opening | KYC commands and onboarding facts |

Cross-context workflows use events, commands, or published APIs. They never use shared mutable tables.

### 2.2 Context mapping and ACLs

Every upstream or legacy model enters through an inbound adapter and Anti-Corruption Layer. Every external event leaves through the outbox and contract/privacy SMT chain. ACLs must:

- Translate external identifiers and status codes into domain language.
- Validate contract version and required semantics.
- Remove fields not approved for the receiving purpose.
- Fail closed when the source cannot be mapped unambiguously.
- Preserve correlation, causation, tenant, consent, and classification metadata.

An SMT protects the messaging boundary; it is not a substitute for authorization in the API or domain use case.

## 3. Tactical DDD

1. The domain layer contains business invariants and depends on neither Spring, JPA, Kafka, nor infrastructure packages.
2. Input ports describe business use cases. Output ports describe capabilities required by those use cases.
3. Application services orchestrate one aggregate transaction and depend only on domain ports.
4. Controllers call input ports and never repositories or messaging adapters.
5. Persistence entities and schema mappings remain infrastructure concerns.
6. An aggregate root is the only external mutation entry point for its consistency boundary. Inheritance from a framework base class is not required.
7. A local database transaction does not mutate two independent business aggregates. Cross-aggregate work uses a process manager, saga, or command/event flow.
8. Aggregate state changes produce domain facts. Infrastructure maps approved facts to external contracts.

The payment vertical slice enforces these rules in `PaymentInitiationArchitectureTest`.

## 4. Reliable Publication

The application must not perform a database write followed by a Kafka write. It persists aggregate state and an `event_outbox` record in the same PostgreSQL transaction. The outbox adapter requires an existing transaction with `Propagation.MANDATORY`.

Debezium reads only committed WAL records. Kafka availability is therefore outside the API mutation path. A Kafka outage can delay publication but cannot create a committed payment without its committed outbox fact.

Required outbox fields include stable event ID, aggregate type and ID, event type, contract name/version, tenant, correlation, causation, trace context, classification, occurrence time, and a dedicated JSON payload. Downstream contracts must never be inferred from arbitrary database row shapes.

## 5. Resilient Consumption

Transport is at least once. Each consumer claims `(event_id, consumer_group)` in a PostgreSQL inbox in the same transaction as its business effect. A duplicate claim is a successful no-op.

Failures use bounded non-blocking retry topics and then a restricted DLT. DLT replay and discard are privileged, audited operations. Redis may accelerate duplicate checks but cannot replace the PostgreSQL uniqueness constraint.

External side effects require the event ID or command idempotency key to be propagated to the external provider. The inbox alone cannot make an uncontrolled external API exactly once.

## 6. Facts and Commands

- `openfinance.provider.*` topics contain immutable facts.
- `openfinance.command.*` topics contain intents owned by exactly one capability.
- Retry and DLT topics inherit the command's ownership and contract.
- Fact replay must never be treated as permission to repeat a command.
- Topic keys preserve aggregate ordering; partition counts are changed only through an ordering-impact review.

## 7. Security and Privacy

1. PostgreSQL, Kafka, Connect, and external identity connections use TLS with peer verification in production.
2. Workload credentials and PII hash salts come from an external secret manager; they are not Helm values or ConfigMaps.
3. Kafka clients use least-privilege ACLs by service account and consumer group.
4. The contract SMT validates allowed contract versions, excludes forbidden fields, and renames internal fields.
5. The privacy SMT masks or hashes classified fields before Kafka serialization and fails closed on schema or policy violations.
6. Logs, metrics, traces, labels, and Kubernetes metadata do not contain customer, account, payment, IBAN, national ID, token, or credential values.
7. Connector REST is cluster-internal and constrained by NetworkPolicy.

## 8. Kubernetes and OpenShift Principles

1. Application and Connect workloads are stateless Deployments; PostgreSQL, Kafka, Redis, identity, secrets, and telemetry backends are managed services or operator-owned resources.
2. Containers run as non-root, drop all Linux capabilities, deny privilege escalation, use `RuntimeDefault` seccomp, and support a read-only root filesystem.
3. No manifest fixes `runAsUser` or `fsGroup`; OpenShift `restricted-v2` may assign an arbitrary UID.
4. Secrets are referenced by name. The chart never creates plaintext production credentials.
5. Startup, liveness, and readiness are distinct. Readiness requires PostgreSQL but deliberately excludes Redis and Kafka from the API mutation path.
6. Rolling updates use `maxUnavailable: 0`, PodDisruptionBudgets, topology spreading, graceful shutdown, and bounded termination.
7. HPA scales the provider. Kafka partition count remains the upper bound on useful consumer concurrency.
8. NetworkPolicy defaults to namespace-local stateful dependencies and explicit ingress/observability namespaces. External CIDRs must be approved and configured.
9. OpenShift Route and Kubernetes Ingress are mutually configurable presentation adapters around the same ClusterIP service.
10. Stateful HA, backups, PITR, broker replication, and operator upgrades are platform responsibilities with tested runbooks.

## 9. Guarantees and Limits

| Guarantee | Mechanism |
|---|---|
| No aggregate/outbox dual-write gap | One PostgreSQL ACID transaction |
| API survives Kafka/Connect outage | No broker call in the mutation transaction |
| No silent committed-event loss | WAL, durable replication slot, replicated Kafka, reconciliation |
| Duplicate delivery does not duplicate local effects | Stable event ID and inbox uniqueness |
| Database schema does not leak to consumers | Dedicated payload, versioned schema, ACL SMT |
| PII policy is applied before Kafka wire | Fail-closed contract and privacy SMTs |
| Portable workload deployment | One Helm chart with Kubernetes and OpenShift adapters |

The system does not claim distributed ACID, globally exactly-once external effects, or that Kafka/outbox replaces a statutory audit archive.

## 10. Definition of Done

A production change must pass domain/application/infrastructure tests, architecture tests, atomicity Testcontainers tests, SMT contract/privacy tests, 85% line coverage, executable-jar build, Helm lint, Kubernetes render, OpenShift render, image scanning, schema compatibility, migration review, and operational evidence review.

Related controls:

- `docs/HEXAGONAL_ARCHITECTURE_GUARDRAILS.md`
- `docs/architecture/OPEN_FINANCE_MICROSERVICE_DECOMPOSITION_DISCOVERY.md`
- `docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md`
- `docs/architecture/decisions/ADR-008-kubernetes-production-deployment.md`
- `docs/architecture/decisions/ADR-015-open-finance-bounded-context-eventing-deployment.md`
- `docs/operations/OPEN_FINANCE_KUBERNETES_OPENSHIFT_DEPLOYMENT.md`
