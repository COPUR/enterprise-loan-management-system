# Git Organization and DDD Repository Topology

Status: Approved; all repository shells governed; Team-plan and 2FA production gates remain

Owner: Architecture Governance

Last updated: 2026-08-03

## 1. Decision

The target GitHub organization is `fintechbankx`, with a configurable override if that login is unavailable or a legal entity requires another name. The organization owns one private repository per independently deployable bounded context. Hexagonal layers remain together inside a service repository and are never split into `domain`, `application`, or `infrastructure` repositories.

The machine-readable source of truth is `governance/github/organization-topology.yaml`. It defines 34 repositories, 11 owning teams, 18 Open Finance business services, three core-banking services, and the required platform, integration, contract, library, and governance repositories.

This design supersedes the planning-only 2026-03 repository list. Remote state is evaluated against the manifest and the dated organization control audit; historical transformation reports are not accepted as current-state evidence.

## 2. Boundary Rules

1. One service repository owns one bounded context and one independently deployable workload.
2. Domain, application, and infrastructure are layers inside a repository, not Git repositories.
3. Each write-owning service has a private database/schema principal and transactional outbox.
4. Each consuming service has its own inbox and idempotent business transaction.
5. Cross-service SQL, foreign keys, repositories, and database transactions are forbidden.
6. Redis and MongoDB are service-owned cache/projection stores, never shared transaction authority.
7. Synchronous dependencies cross a versioned API and ACL; asynchronous dependencies cross versioned facts or commands.
8. Shared libraries contain technical primitives only. Domain policy cannot move into `shared-java-kernel`.
9. OpenAPI, AsyncAPI, and event schemas are independently governed contracts, not copied source DTOs.
10. A repository is provisioned before extraction, but production authority moves only after its service exit gate passes.

## 3. Organization Structure

```mermaid
flowchart TB
    ORG["GitHub organization: fintechbankx"] --> PROJECT["Project: Open Finance DDD Microservices Transformation"]
    ORG --> OF["Open Finance: 18 service repositories"]
    ORG --> CORE["Core banking: 3 service repositories"]
    ORG --> PLATFORM["Platform: 7 repositories"]
    ORG --> ACL["Integration ACL: 1 plugin repository"]
    ORG --> CONTRACTS["Contracts: 3 repositories"]
    ORG --> SHARED["Shared technical kernel: 1 library repository"]
    ORG --> GOV["Architecture governance: 1 repository"]
```

### 3.1 Teams

| Team slug | Responsibility |
|---|---|
| `open-finance-consent` | Consent and authorization lifecycle |
| `open-finance-payments` | Initiation, execution, CoP, bulk, recurring, RtP, and FX |
| `open-finance-data` | Personal, business, and banking metadata projections |
| `open-finance-open-data` | ATM and open-product authorities |
| `open-finance-insurance` | Insurance data and quote lifecycle |
| `open-finance-onboarding` | Dynamic onboarding and evidence workflow |
| `risk-and-compliance` | Risk decisions and compliance screening |
| `core-banking` | Customer, lending, and core payment processing |
| `platform-runtime` | Gateway, identity, Kafka, Connect, and observability |
| `platform-devsecops` | Build conventions, GitOps, Kubernetes/OpenShift, and infrastructure |
| `architecture-governance` | Contracts, shared-kernel approval, ADRs, and policy |

### 3.2 Repository namespaces

| Type | Pattern | Example |
|---|---|---|
| Open Finance service | `openfinance-<capability>-service` | `openfinance-payment-execution-service` |
| Core service | `<domain>-<capability>-service` | `lending-loan-lifecycle-service` |
| Platform | `platform-<capability>` | `platform-api-gateway` |
| Integration plugin | `integration-<technology>-<purpose>` | `integration-kafka-connect-open-finance-acl` |
| Contract catalogue | `contracts-<contract-type>` | `contracts-asyncapi` |
| Shared library | `shared-<technology>-<scope>` | `shared-java-kernel` |
| Governance | `governance-<scope>` | `governance-architecture` |

The GitHub organization already supplies the brand namespace, so repository names do not repeat `fintechbankx-`.

## 4. Java Namespace Contract

All newly extracted Java code moves under `com.fintechbankx`:

```text
com.fintechbankx.openfinance.<boundedcontext>
com.fintechbankx.customer
com.fintechbankx.lending.loan
com.fintechbankx.payments.processing
com.fintechbankx.platform.<capability>
com.fintechbankx.integration.openfinance.connect
com.fintechbankx.shared
```

Current packages such as `com.enterprise.openfinance`, `com.bank`, and `com.amanahfi` remain supported during strangler migration. A package rename occurs inside the destination repository with contract tests proving that external APIs and event schemas did not change accidentally.

## 5. Standard Service Repository

```text
<bounded-context>-service/
|-- README.md
|-- CODEOWNERS
|-- build.gradle
|-- settings.gradle
|-- gradle/
|-- src/main/java/com/fintechbankx/<domain>/<context>/
|   |-- domain/
|   |   |-- model/
|   |   |-- event/
|   |   `-- port/
|   |-- application/
|   |   |-- command/
|   |   |-- query/
|   |   `-- service/
|   `-- infrastructure/
|       |-- adapter/in/web/
|       |-- adapter/in/messaging/
|       |-- adapter/out/persistence/
|       |-- adapter/out/messaging/
|       `-- config/
|-- src/main/resources/db/migration/
|-- src/test/
|-- contracts/
|-- deploy/helm/
|-- docs/adr/
`-- .github/workflows/
```

ArchUnit enforces inward dependency direction. Domain code cannot import Spring, JPA, Kafka, Redis, MongoDB, servlet, or gateway types. Application services depend on domain ports. Adapters own framework APIs and mapping.

## 6. GitHub Project

Project title: `Open Finance DDD Microservices Transformation`

Required fields:

| Field | Values |
|---|---|
| Status | Backlog, Ready, In Progress, Review, Gate, Done |
| Wave | 0 through 5 |
| Bounded Context | One value per service repository |
| Repository Type | Service, Platform, Plugin, Contract, Library, Governance |
| Owning Team | Team slug from the topology manifest |
| Cutover Gate | Not Started, Shadow, Reconciled, Approved, Rolled Back |
| Risk | Low, Medium, High, Regulatory |
| Target | Local, Kubernetes, OpenShift, Production |

Required views:

1. Portfolio roadmap grouped by wave.
2. Service extraction board grouped by status.
3. Regulatory readiness filtered by High/Regulatory risk.
4. Team workload grouped by owning team.
5. Cutover dashboard filtered to Shadow, Reconciled, or Approved.

Issues and pull requests are linked to this Project. Repositories themselves are linked as Project resources; repository creation does not imply migration completion.

## 7. Repository Rulesets

All repositories are private and use `main` as the default branch.

The following rules are the required target policy. GitHub Team or Enterprise is a hard prerequisite for enforcing organization rulesets and code-security controls on private repositories. On GitHub Free, repositories remain pre-production bootstrap targets. Administrative repository-shell provisioning is permitted after explicit owner approval, but source extraction, implementation pull requests, credentials, data, traffic, release authority, and production cutover must not begin until the mandatory gates pass.

`main` rules:

- Pull request required; direct push disabled.
- Two approvals for service, contract, shared-kernel, and governance repositories.
- CODEOWNERS approval required and stale approvals dismissed.
- Linear history or squash merge; force push and deletion disabled.
- Signed commits required after organization signing keys are enrolled.
- Required checks: `ci/build`, `ci/test`, `ci/architecture`, `ci/security`, `ci/contracts`, `ci/sbom`.
- Secret scanning, push protection, Dependabot, dependency review, CodeQL, SBOM, provenance, and artifact signing enabled.

Release tags are immutable and created only by the release workflow. Production images use signed immutable digests.

## 8. Deployment Contract

Every service repository produces one OCI image and one independently versioned Helm release. Kubernetes and OpenShift use the same chart contract with environment-specific values.

Required resources include Deployment, Service, ServiceAccount, PodDisruptionBudget, HPA, NetworkPolicy, ServiceMonitor, startup/readiness/liveness probes, and an approved Ingress or OpenShift Route. Workloads use arbitrary non-root UIDs, read-only filesystems, dropped capabilities, `RuntimeDefault` seccomp, workload identity, mTLS, external secrets, topology spreading, and graceful shutdown.

Kafka, Redis, and Kafka Connect are not mutation-path readiness dependencies. A service remains available for local PostgreSQL aggregate/outbox commits during broker outages.

## 9. Extraction Waves

| Wave | Scope | Exit condition |
|---:|---|---|
| 0 | Platform, contracts, ACL plugin, build conventions, shared kernel, governance | Organization controls and reusable pipelines operational |
| 1 | Consent, payment initiation, payment execution, confirmation of payee | Atomicity, inbox/outbox, FAPI, retry/DLT, and reconciliation proven |
| 2 | Personal/business data, metadata, risk, compliance | Kafka-fed projections and decision contracts proven |
| 3 | ATM, products, bulk, recurring, request to pay | Public/open-data and payment-product releases independently operable |
| 4 | FX, insurance data/quotes, dynamic onboarding | ACL and regulated-data evidence accepted |
| 5 | Customer, lending, and core payment contexts | Legacy authority retired after shadow and reconciliation gates |

Extraction preserves Git history. Single-root candidates use a filtered temporary clone. Multi-layer capability slices are assembled from domain, application, and infrastructure paths, then validated with architecture and contract tests. The original monorepo remains authoritative until traffic, data, event, rollback, and retention evidence is approved. Dual writes are forbidden during migration.

## 10. Provisioning

The organization itself must be created by a GitHub organization owner because ordinary repository tooling cannot safely establish ownership, billing, SAML, or enterprise policy.

After the organization exists and `gh` authentication is valid:

```bash
npm ci --prefix tools/validation-node
npm --prefix tools/validation-node run topology:validate
npm --prefix tools/validation-node run topology:plan

node tools/validation-node/src/bin/github-ddd-topology.mjs apply \
  --org fintechbankx \
  --confirm-org fintechbankx
```

Provisioning is idempotent. It creates missing private repositories and teams, grants the owning team push access, creates or finds the portfolio Project, and links repositories. It does not transfer production authority or delete monorepo source.

## 11. Current Provisioning State

As of 2026-08-03, GitHub authentication and organization ownership are active for `fintechbankx`. The complete repository topology has been administratively provisioned, governed, and remotely audited:

- All 34 manifest repository shells exist, are private, and have a non-empty default branch named `main`.
- The topology comprises 13 Wave 0 foundation repositories and 21 Waves 1-5 service repositories.
- All 11 manifest teams exist as closed organization teams with `COPUR` as bootstrap maintainer.
- Each repository is assigned to its manifest-defined owning team.
- Default repository permission is `none`; member repository creation is disabled; web commit signoff is required.
- Every repository has a squash-only merge policy, automatic branch deletion, machine-readable ownership, CODEOWNERS, security policy, Dependabot configuration, ADR root, and governance workflow pinned to `actions/checkout@v7`.
- Organization Project `#1`, `Open Finance DDD Microservices Transformation`, is private and contains the six-state workflow, seven custom governance fields, and five required views.
- All 34 repositories are linked to Project `#1` and represented by governed portfolio items. The 13 Wave 0 assignments are in `Gate`; the 21 Waves 1-5 assignments remain in `Backlog` until their entry criteria pass.
- A repeat governance run reported `initialized 0; updated 0`, proving the managed baseline is idempotent after full-topology provisioning.

Repository creation is administrative preparation only. No business-service source, history, credentials, data, event authority, or traffic has moved from the monorepo, and every Project `Cutover Gate` remains `Not Started`. The organization is currently on GitHub Free, which does not support the required private-repository rulesets or advanced code-security enforcement. Before source extraction or implementation pull requests begin, owners must upgrade to GitHub Team or Enterprise, enforce the target rulesets and required checks, verify 2FA for every member and enable the organization requirement, assign primary and backup maintainers, and install the approved security integrations. The monorepo remains the sole implementation and production authority until each service independently passes its extraction and cutover gates. Detailed evidence is recorded in `GITHUB_ORGANIZATION_CONTROL_AUDIT_2026-08-03.md`.
