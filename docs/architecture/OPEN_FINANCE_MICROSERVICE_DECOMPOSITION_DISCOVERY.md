# Open Finance Microservice Decomposition Discovery

Status: Target architecture and migration baseline

Owner: Open Finance Architecture

Last updated: 2026-08-03

## 1. Decision

The Open Finance platform will be decomposed into **18 independently deployable business services**. Kafka Connect and Debezium, the API gateway, identity, PostgreSQL, Kafka, Redis, and observability are platform workloads or managed dependencies and are not counted as business microservices.

A Java package is not automatically a microservice. A service boundary is justified by business ownership, an independent domain model, private data authority, security policy, release cadence, failure isolation, or scaling profile. During strangler migration, one deployable may temporarily host several capabilities, but direct access to another context's tables is forbidden.

## 2. Repository Discovery

The provider Helm chart deploys one business application, `open-finance-provider`, plus one Kafka Connect worker and connector-registration Job. The provider source contains 15 Open Finance capability packages, although its executable currently scans only Payment Initiation. The other capability packages are code boundaries, not independently operable services.

Seven standalone Gradle builds also exist under `services/`. They overlap the provider and are not included in the root Gradle build or the current Helm release.

| Standalone candidate | Current maturity | Framework | Gate result |
|---|---|---|---|
| Banking Metadata | Substantive read service, 63 main Java files | Spring Boot 4.1.0, Java 25, MongoDB, Redis | Tests and 85% coverage gate pass |
| Business Financial Data | Substantive read service, 56 main Java files | Spring Boot 4.1.0, Java 25, MongoDB, Redis | Tests and 85% coverage gate pass |
| Consent Authorization | Durable write service with transactional outbox | Spring Boot 4.1.0, Java 25, PostgreSQL/Flyway; H2 local default | Tests and 85% coverage gate pass |
| Personal Financial Data | Substantive read service, 55 main Java files | Spring Boot 4.1.0, Java 25, MongoDB, Redis | Tests and 85% coverage gate pass |
| ATM Directory | Launcher shell, one main Java file | Spring Boot 4.1.0, Java 25 | Contract and coverage gates pass |
| Confirmation of Payee | Launcher shell, one main Java file | Spring Boot 4.1.0, Java 25 | Contract and coverage gates pass |
| Open Products | Launcher shell, one main Java file | Spring Boot 4.1.0, Java 25 | Contract and coverage gates pass |

The service baseline now provides unique build identities and executable jars for all seven candidates. Banking Metadata, Business Financial Data, Personal Financial Data, and Consent Authorization have verified OCI inputs and independently renderable Kubernetes/OpenShift releases using `services/helm/open-finance-service`. Consent Authorization now persists consent aggregates, authorization codes, token sessions, and internal-secret metadata in PostgreSQL through Flyway-owned tables. Consent lifecycle mutations append versioned facts to its local outbox in the same transaction. ATM Directory, Confirmation of Payee, and Open Products remain launcher shells and have no production deployment values.

The three read services use MongoDB as a rebuildable projection and Redis as cache, never as cross-context authority. Their deployment release units are implemented; production ownership cutover still requires Kafka-fed projection consumers, reconciliation, external secrets, approved image registry/digests, and environment-specific SLO evidence. Consent's H2 default remains local/test-only. Its production profile requires PostgreSQL, runs Flyway before Hibernate schema validation, includes database health in readiness, and obtains credentials and JWT key material from the referenced external Secret.

Consent's dedicated Debezium definition tails only `consent_authorization.event_outbox`, routes facts to `openfinance.provider.consent.v1`, and applies the contract ACL and PII SMT chain before publication. The external customer reference is salted and hashed, revocation context is masked, and invalid contract/classification records fail closed. Testcontainers verifies aggregate/outbox rollback atomicity, durable token revocation, and a single successful consumer under concurrent authorization-code exchange.

The combined gate is `scripts/verify-open-finance-services.sh`. It runs every service test and 85% line-coverage gate, validates the Kafka Connect contract/privacy SMT module, builds every executable jar, verifies Docker inputs and connector JSON, renders Kubernetes and OpenShift resources, and checks restricted runtime settings. `BUILD_IMAGES=true` adds local OCI builds.

The root `risk-context` and `compliance-context` are layered Gradle modules without executable Spring Boot entry points. They are bounded-context code, not deployed microservices today.

## 3. Target Business Services

| # | Service | Owns | Authoritative state and event role |
|---:|---|---|---|
| 1 | Consent Authorization | Consent grant, scope, purpose, SCA, revocation, TPP binding | PostgreSQL aggregate/outbox; emits consent facts |
| 2 | Payment Initiation | Payment instruction and API idempotency lifecycle | PostgreSQL aggregate/outbox; emits payment facts and execution commands |
| 3 | Payment Execution | Execution workflow and core-banking ACL | PostgreSQL inbox/workflow/outbox; consumes execution commands |
| 4 | Personal Financial Data | Consented personal account, balance, and transaction views | PostgreSQL control state; rebuildable Mongo/Redis projections; consumes provider facts |
| 5 | Business Financial Data | Corporate accounts, liquidity, transactions, and treasury views | PostgreSQL control state; rebuildable Mongo/Redis projections |
| 6 | Confirmation of Payee | Payee-name matching and verification decisions | PostgreSQL request/decision/outbox; consumes verification commands |
| 7 | Banking Metadata | Account parties, standing orders, and transaction metadata | PostgreSQL control state; rebuildable read projections |
| 8 | ATM Directory | ATM locations, capabilities, and availability | PostgreSQL directory authority/outbox; compacted state facts |
| 9 | Open Products | Public banking, credit, wealth, and insurance product catalogue | PostgreSQL catalogue authority/outbox; compacted state facts |
| 10 | Bulk Payments | Batch aggregate, item validation, and batch lifecycle | PostgreSQL aggregate/outbox; execution commands by item or partition |
| 11 | Recurring Payments | Mandates, schedules, limits, and variable recurring payments | PostgreSQL aggregate/outbox; scheduled payment commands |
| 12 | Request to Pay | Request, response, expiry, and settlement intent | PostgreSQL aggregate/outbox; request facts and payment commands |
| 13 | Foreign Exchange | Quote, rate lock, expiry, and conversion instruction | PostgreSQL aggregate/outbox; immutable quote and execution facts |
| 14 | Insurance Data | Consented policy, coverage, premium, and claim views | PostgreSQL control state; rebuildable projections |
| 15 | Insurance Quotes | Quote, underwriting decision, premium, and offer lifecycle | PostgreSQL aggregate/outbox; underwriting commands and quote facts |
| 16 | Dynamic Onboarding | Applicant journey, evidence, verification, and account-opening state | PostgreSQL aggregate/outbox; KYC/compliance commands |
| 17 | Risk Decisioning | Fraud, affordability, credit, and transaction risk decisions | PostgreSQL decision/outbox; consumes assessment commands |
| 18 | Compliance Screening | KYC, AML, sanctions, and policy decisions | PostgreSQL decision/outbox; consumes screening commands |

Payment initiation and execution are separated because API latency, availability, security boundaries, scaling, and failure behavior differ. The command boundary also keeps core-banking outages away from the initiation transaction.

The 18-service baseline maps the 15 Phase 1 UAE Open Finance Standards v2.0 use cases to 14 primary standards-facing services plus Consent Authorization, Payment Execution, Risk Decisioning, and Compliance Screening. Two boundaries remain subject to ADR approval: remittance transfer/settlement is broader than the current Foreign Exchange aggregate, and product lead submission is a write lifecycle distinct from the Open Products catalogue. See `OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md`; the baseline count must not change until those ADRs are approved.

## 4. Runtime Topology

```mermaid
flowchart LR
    EDGE["API gateway and FAPI policy"] --> API["API-facing bounded-context services"]
    API --> PG["Private PostgreSQL authority and outbox per service"]
    PG --> DBZ["Debezium and fail-closed ACL/PII SMTs"]
    DBZ --> FACTS["Versioned provider fact topics"]
    API --> COMMANDS["Versioned command topics"]
    FACTS --> WORKERS["Projection, decision, and workflow services"]
    COMMANDS --> WORKERS
    WORKERS --> INBOX["Private inbox and business transaction"]
    WORKERS --> RETRY["Retry topics and restricted DLT"]
    FACTS --> PROJECTIONS["Rebuildable MongoDB/Redis read projections"]
```

Each service has its own database or strongly isolated schema and database principal. Physical PostgreSQL clusters may be shared initially for cost, but cross-service SQL, foreign keys, repositories, and transactions are prohibited. Every write-owning service has a local outbox; every event-consuming service has a local inbox.

## 5. Topic Ownership

- Facts use `openfinance.provider.<capability>.v<major>` and are owned by the producing service.
- Commands use `openfinance.command.<capability>.<intent>.v<major>` and have exactly one owning consumer group.
- Aggregate ID is the Kafka key where ordering is required.
- Immutable financial facts use time-based retention and an archive policy.
- Directory and latest-state projections use compaction, with tombstone rules defined in the contract.
- Retry topics and DLTs are service-owned; replay and discard are privileged audited operations.
- Contract and privacy SMTs run before the Kafka wire and fail closed.

## 6. Kubernetes and OpenShift Deployment Contract

Every business service must independently provide an OCI image and Helm values while reusing a common library chart. A production release requires:

- Deployment, ClusterIP Service, ServiceAccount, PodDisruptionBudget, HPA, NetworkPolicy, ServiceMonitor, and approved Ingress or OpenShift Route.
- Arbitrary non-root UID support, read-only root filesystem, dropped capabilities, `RuntimeDefault` seccomp, and no privileged SCC.
- Separate readiness, liveness, and startup probes. Kafka, Connect, and Redis are excluded from mutation-path readiness.
- External Secrets or approved secret-store injection; no credentials or PII salts in ConfigMaps or Helm values.
- Topology spreading, `maxUnavailable: 0`, graceful shutdown, resource requests/limits, and namespace-level quotas.
- Service-specific Kafka ACLs, consumer groups, database principals, SLOs, alerts, dashboards, and runbooks.

The platform dependencies are operator-managed or managed services. Local Docker Compose remains a development topology and is not a production deployment model.

### 6.1 Service discovery

Synchronous internal calls resolve stable Kubernetes Service DNS names, for example `consent-authorization.<namespace>.svc.cluster.local`; OpenShift uses the same Kubernetes discovery mechanism. The API gateway owns external route discovery and health-aware routing. Kafka topics and consumer groups provide asynchronous discovery and decoupling. Eureka, Consul, pod IPs, and hard-coded host lists are not introduced because Kubernetes already supplies the authoritative runtime service registry.

Service-to-service authorization uses workload identity and mTLS policy independently of name resolution. Callers use bounded timeouts, circuit breakers, and contract-versioned clients; a discovered endpoint is not assumed healthy or authorized merely because DNS resolves it.

## 7. Migration Sequence

1. **Foundation:** freeze public API/event contracts, provision gateway routing, service identities, topic ACLs, schema controls, common Helm library, and per-service telemetry.
2. **Critical payment path:** extract Consent Authorization, Payment Initiation, Payment Execution, and Confirmation of Payee. Preserve the existing outbox event IDs and idempotency semantics.
3. **Read domains:** cut over Personal Financial Data, Business Financial Data, and Banking Metadata. Build projections from facts, compare shadow responses, then move gateway traffic.
4. **Directories and payment products:** implement ATM Directory, Open Products, Bulk Payments, Recurring Payments, and Request to Pay behind stable contracts.
5. **Advanced finance:** extract Foreign Exchange, Insurance Data, Insurance Quotes, and Dynamic Onboarding.
6. **Decision services:** make Risk Decisioning and Compliance Screening executable services and replace in-process calls with owned commands and facts.
7. **Retirement:** remove migrated packages from the provider only after traffic, event, reconciliation, rollback, and retention evidence is accepted.

Migration uses a strangler approach. Database replication can bootstrap a read projection, but a new service becomes authoritative only through an approved ownership cutover. Dual writes are forbidden; producers publish through their local transactional outbox throughout the migration.

## 8. Production Exit Gate Per Service

A candidate is independently deployable only when it has a Boot 4.1/Java 25 executable, private persistence migrations, outbox/inbox as applicable, versioned API and event contracts, contract and privacy tests, at least 85% line coverage with meaningful branch tests, Testcontainers atomicity/idempotency tests, OCI build, Kubernetes and OpenShift renders, security scans, SLO telemetry, failure drills, data migration/reconciliation evidence, and an owned rollback runbook.

Related architecture:

- `docs/architecture/OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md`
- `docs/architecture/OPEN_FINANCE_UAE_V2_USE_CASE_MICROSERVICE_MAPPING.md`
- `docs/architecture/GIT_ORGANIZATION_DDD_REPOSITORY_TOPOLOGY.md`
- `docs/architecture/OPEN_FINANCE_DDD_EVENTING_PRINCIPLES.md`
- `docs/architecture/OPEN_FINANCE_PROVIDER_OUTBOX_ACL_HLD.md`
- `docs/architecture/decisions/ADR-015-open-finance-bounded-context-eventing-deployment.md`
