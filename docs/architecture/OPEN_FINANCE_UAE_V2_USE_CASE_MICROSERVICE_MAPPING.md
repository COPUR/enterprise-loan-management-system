# UAE Open Finance Standards v2.0 Use Case and Microservice Mapping

Status: Architecture baseline and implementation backlog

Owner: Open Finance Architecture Governance

Last reviewed: 2026-08-03

## 1. Purpose and Authority

This document maps the 15 Phase 1 use cases published under the [CBUAE Open Finance Standards v2.0 use-case catalogue](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225825/Open+Finance+Banking+Insurance+and+FX+Houses+included+within+Standards+v2.0) to the provider bounded contexts and independently deployable repositories defined in `governance/github/organization-topology.yaml`.

The source page is current at version 4, published on 2025-05-07. Its child pages define the use-case descriptions, customer segments, categories, and representative API functionality. This mapping is a provider architecture interpretation. It does not replace the normative CBUAE API, security profile, consent, conformance, or certification artifacts.

The synchronous/API, Kafka fact/command and Debezium outbox decisions for each use case are defined in `OPEN_FINANCE_KAFKA_DEBEZIUM_INTEGRATION_ANALYSIS.md`.

## 2. Boundary Interpretation

A regulatory use case is an external customer journey, not automatically a microservice. A single use case may compose several bounded contexts, while one cohesive read-model service may support more than one use case.

The provider applies these rules:

1. The API gateway exposes the standards contract but owns no business state.
2. Consent Authorization owns grants, purpose, scope, SCA evidence, TPP binding, and revocation.
3. Each write-owning bounded context owns its PostgreSQL aggregate, inbox/outbox, audit history, and idempotency rules.
4. Read services own consent-filtered projections, not the source banking or insurance ledger.
5. Payment Initiation owns customer intent; Payment Execution owns execution and provider status.
6. Commands express intent and facts express completed state changes. They use separate Kafka topics.
7. Cross-context composition uses versioned APIs or events. Cross-service SQL and shared transactions are forbidden.
8. A standards endpoint may be implemented by an edge facade, but the facade cannot become a second domain authority.

## 3. Standards Traceability

| Use case | Standards scope | Segments | Primary bounded context and repository | Supporting authorities | Coverage decision |
|---|---|---|---|---|---|
| [UC001](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225845) Personal Financial Management | Accounts, balances, transactions, optional beneficiaries and mandates | Consumer | Personal Financial Data - `openfinance-personal-financial-data-service` | Consent Authorization, Open Products, API Gateway | Covered; projection and consent tests required |
| [UC002](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225866) Business Financial Management | Business accounts, balances, transactions, cashflow and accounting views | SME, Corporate | Business Financial Data - `openfinance-business-financial-data-service` | Consent Authorization, Banking Metadata | Covered; corporate entitlement tests required |
| [UC003](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225887) Banking Customer Details / Confirmation of Payee | Discovery, payee confirmation, payment-status assurance | Consumer, SME, Corporate | Confirmation of Payee - `openfinance-confirmation-of-payee-service` | Payment Execution, Compliance Screening | Covered by composition; CoP must not own payment status |
| [UC004](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225913) Banking Metadata | Parties, products, direct debits, standing orders, scheduled payments, overdrafts and transaction metadata | Consumer, SME, Corporate | Banking Metadata - `openfinance-banking-metadata-service` | Personal and Business Financial Data | Covered; metadata provenance and freshness SLO required |
| [UC005](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225934) Corporate Treasury Data | Sweeps, real and virtual accounts, FX arrangements, balances and transaction history | Consumer, SME, Corporate | Business Financial Data - `openfinance-business-financial-data-service` | Foreign Exchange, Banking Metadata | Partial; add virtual-account, sweep and FX-arrangement projections |
| [UC006](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225955) Single, Future and International Payments | Payment consent, instant and future-dated payments, international payments, refunds, request-to-pay and file payments | Consumer, SME, Corporate | Payment Initiation - `openfinance-payment-initiation-service` | Payment Execution, Consent Authorization, Foreign Exchange, Bulk Payments, Request to Pay | Covered by decomposition; gateway routing and end-to-end status contract required |
| [UC007](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225976) Variable Recurring Payments | Fixed and variable recurring mandates, top-up and part-pay | Consumer, SME, Corporate | Recurring Payments - `openfinance-recurring-payments-service` | Consent Authorization, Payment Execution, Risk Decisioning | Covered; mandate limits and revocation race tests required |
| [UC008](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120225997) Corporate Payments | File and bulk payments, real-time liquidity movement, sweeps and reports | SME, Corporate | Bulk Payments - `openfinance-bulk-payments-service` | Business Financial Data, Payment Execution, Consent Authorization | Covered; item-level reconciliation and partial-failure contract required |
| [UC009](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120226018) Insurance Data Sharing | Employment, health, home, life, motor, renter and travel policy/payment data | Consumer | Insurance Data - `openfinance-insurance-data-service` | Consent Authorization, Compliance Screening | Partial contract coverage; seven product-family schemas and scopes required |
| [UC010](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/120226039) Insurance Quote Initiation | Quote and policy initiation for seven insurance product families | Consumer | Insurance Quotes - `openfinance-insurance-quotes-service` | Insurance Data, Consent Authorization, Risk Decisioning, Compliance Screening | Partial contract coverage; product-family quote and policy state machines required |
| [UC011](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/383647745) FX and Remittance Quote / Service Initiation | Actionable FX and remittance quotes, acceptance, charges and optional onboarding | Consumer, SME | Foreign Exchange - `openfinance-foreign-exchange-service` | Dynamic Onboarding, Compliance Screening, Payment Execution | Gap; current boundary covers FX quote/deal but not remittance transfer and settlement authority |
| [UC012](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/383680513) Dynamic Account Opening | Open an account with an LFI to execute an FX/remittance quote or as a standalone journey | Consumer, SME | Dynamic Onboarding - `openfinance-dynamic-onboarding-service` | Customer Profile, Platform Identity, Compliance Screening | Covered as orchestration; core account authority remains behind an ACL |
| [UC013](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/383647763) Pay Request | Creditor request, debtor response, expiry and accepted payment initiation | Consumer, SME, Corporate | Request to Pay - `openfinance-request-to-pay-service` | Consent Authorization, Payment Initiation, Payment Execution | Covered; correlation across request, consent and payment IDs required |
| [UC014](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/383647781) Products Data | Product discovery/comparison plus lead submission; includes FX-house product and customer data | Consumer | Open Products - `openfinance-open-products-service` | Personal Financial Data, Banking Metadata | Gap; catalogue reads are covered, but `POST /leads` has no explicit write authority |
| [UC015](https://openfinanceuae.atlassian.net/wiki/spaces/OF/pages/383647799) ATM Data | Location, operational status, fees, currencies and supported services | Consumer | ATM Directory - `openfinance-atm-directory-service` | API Gateway, provider ingestion adapters | Covered; real-time availability freshness and stale-data behavior required |

## 4. Microservice Portfolio

The current topology contains 18 Open Finance business-service repositories:

- 14 primary standards-facing services cover the 15 published use cases. UC005 shares the Business Financial Data boundary with UC002.
- Consent Authorization and Payment Execution are reusable transaction authorities used by several journeys.
- Risk Decisioning and Compliance Screening are reusable decision authorities.

The topology manifest records primary ownership in each Open Finance repository's `standardsUseCases` array. Validation requires UC001 through UC015 to appear exactly once, rejects unknown IDs and duplicate primary ownership, and propagates the assignment into repository README and `OWNERSHIP.yaml` governance metadata.

This is intentionally not a 15-use-case-to-15-service mapping. The DDD boundary follows aggregate ownership, consistency rules, language, scaling, and regulatory evidence rather than the catalogue row count.

### 4.1 Required boundary decisions

Two capabilities must not be hidden inside an unrelated aggregate:

1. **Remittance lifecycle:** approve an ADR choosing either a dedicated `openfinance-remittance-service` or an explicit rename and expansion of the Foreign Exchange boundary. A dedicated service is preferred because beneficiary, corridor, transfer, settlement, return, cancellation, compliance hold, and reconciliation have a lifecycle distinct from quote pricing and rate locking.
2. **Product lead lifecycle:** approve an ADR choosing either a dedicated `openfinance-product-leads-service` or a clearly separated write aggregate in Open Products. A dedicated service is preferred when leads require assignment, consent evidence, status, retention, distribution, or conversion tracking.

If both dedicated boundaries are approved, the Open Finance business-service count becomes 20 and the organization topology becomes 36 repositories in total. Repository creation must follow ADR approval and topology validation; this document alone does not authorize provisioning.

### 4.2 Supporting platform repositories

The following are deployment units but not use-case domain authorities:

| Platform capability | Repository | Responsibility |
|---|---|---|
| Edge and standards facade | `platform-api-gateway` | FAPI routing, request validation, throttling and response composition |
| Identity and authorization server | `platform-identity` | OAuth 2.1/FAPI authorization, PAR/JAR/JARM, DPoP and mTLS identity |
| Event transport | `platform-event-streaming` | Kafka topics, quotas, schemas, retry/DLT and consumer isolation |
| CDC anti-corruption layer | `integration-kafka-connect-open-finance-acl` | Debezium routing, contract projection, header propagation and PII controls |
| Observability | `platform-observability` | Metrics, traces, logs, audit correlation and SLO evidence |
| Contract catalogues | `contracts-openapi`, `contracts-asyncapi`, `contracts-event-schemas` | External API, message and schema governance |

## 5. External Contract Ownership

Representative API families from the standards catalogue map as follows. Exact paths, payloads, scopes, error models, pagination and security requirements remain governed by the normative specifications.

| API family | Owning service |
|---|---|
| Account-access, payment and insurance consents | Consent Authorization |
| Accounts, balances and transactions | Personal or Business Financial Data according to subject type |
| Beneficiaries, parties, direct debits, scheduled payments and standing orders | Banking Metadata |
| Payee discovery and confirmation | Confirmation of Payee |
| Payment initiation and query | Payment Initiation facade over Payment Execution status |
| File payment submission and reports | Bulk Payments |
| Recurring payment mandates and executions | Recurring Payments |
| Insurance policies and payment details | Insurance Data |
| Insurance quotes and quote acceptance | Insurance Quotes |
| FX quote creation, query and acceptance | Foreign Exchange |
| Remittance transfer and settlement | Boundary ADR required |
| Dynamic account opening | Dynamic Onboarding facade over core account ACL |
| Pay request lifecycle | Request to Pay |
| Product catalogue | Open Products |
| Product lead submission | Boundary ADR required |
| ATM directory | ATM Directory |

## 6. Event and Data Rules

Every state-changing standards operation follows the same reliability model:

1. Validate FAPI identity, DPoP/mTLS binding, consent, scope, purpose and idempotency key.
2. Mutate the local aggregate and append the external contract event to `event_outbox` in one PostgreSQL transaction.
3. Debezium captures the outbox insert and Kafka Connect applies the ACL/PII SMT before Kafka persistence.
4. Consumers use a database-backed inbox with a unique event and consumer-group key.
5. Redis accelerates authorized reads but is never a mutation-path authority.
6. Every audit record preserves event ID, consent ID, TPP ID, subject pseudonym, correlation ID and `traceparent` according to retention policy.

Read services must enforce consent at query time even when the projection was built from previously authorized provider facts. Revocation stops new access immediately and triggers the approved retention/deletion workflow without rewriting immutable audit evidence.

## 7. Implementation Backlog

| Priority | Work item | Acceptance evidence |
|---|---|---|
| P0 | ADR for FX versus Remittance bounded contexts | Aggregate/lifecycle comparison, data authority, event catalogue, failure model and migration decision approved |
| P0 | ADR for Product Catalogue versus Product Lead bounded contexts | Lead state machine, consent/retention requirements, ownership and repository decision approved |
| P0 | Standards contract traceability for UC001-UC015 | Every published operation mapped to OpenAPI operation ID, OAuth scope, service owner and contract test |
| P0 | Consent matrix | Account, payment, insurance and onboarding consent purposes/scopes mapped to policies and negative tests |
| P1 | UC003 payment-status composition | CoP and Payment Execution remain separate authorities; gateway contract and trace continuity proven |
| P1 | UC005 corporate treasury projections | Virtual accounts, sweeps, liquidity and FX arrangement schemas, freshness SLOs and reconciliation tests |
| P1 | UC006 refund ownership | Refund aggregate and status transitions assigned to Payment Initiation/Execution or a separately approved boundary |
| P1 | UC009/UC010 insurance product families | Seven product schemas, quote/policy state machines, scopes, masking and retention tests |
| P1 | UC011/UC012 quote-to-onboarding journey | Quote expiry, onboarding, KYC/AML, account creation and resumption compensation tested end to end |
| P1 | UC013 request-to-payment correlation | Request, consent, payment, event and trace identifiers reconciled across retry and DLT paths |
| P1 | UC015 real-time ATM status | Provider ingestion, stale-data markers, compaction, location search and outage behavior tested |
| P2 | Consumer/SME/corporate entitlement matrix | Subject type, delegated authority, maker-checker and corporate role tests for every applicable use case |
| P2 | Kubernetes/OpenShift release evidence | Independent chart, non-root security, NetworkPolicy, autoscaling, probes, ServiceMonitor and rollback test per service |

## 8. Definition of Done

A use case is not complete because an endpoint exists. Completion requires:

- Normative OpenAPI and security-profile conformance.
- AsyncAPI and event-schema compatibility checks for every emitted fact and command.
- Domain, application, adapter, integration, contract, security and failure-path tests.
- At least 85 percent line and branch coverage without excluding business code.
- Atomic aggregate/outbox evidence and inbox duplicate/race evidence.
- PII classification, masking, retention and audit evidence.
- Kafka, Redis, downstream LFI and connector outage tests.
- Performance SLOs by use case and customer segment.
- Independently deployable Kubernetes and OpenShift release evidence.
- Shadow traffic, reconciliation, rollback and approved Project cutover gate.

Until those gates pass, the monorepo and existing provider systems remain the implementation and production authority.
