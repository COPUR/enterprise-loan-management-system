# Module Ownership Map

## Purpose

Provide the single authoritative ownership and canonical-target reference for every top-level directory in `COPUR/enterprise-loan-management-system`, including bounded contexts, shared foundations, platform runtimes, infrastructure, governance controls, and duplicate/legacy folder mappings resolved under **ST-017** (`ELMS-10`).

Machine-readable authority: [`governance/folder-ownership-mapping.yaml`](../../governance/folder-ownership-mapping.yaml), enforced in CI via `tools/validation/validate-folder-ownership-mapping.sh`.

## Domain Product Streams (Bounded Contexts)

| Area | Scope | Primary Owner | Supporting Owner |
| --- | --- | --- | --- |
| `open-finance-context/` | Consent, AIS, CoP, Open Finance integration | Open Finance Stream | Security Platform |
| `loan-context/` | Loan lifecycle, origination, servicing, journeys | Lending Stream | Risk + Compliance |
| `payment-context/` | Payment initiation and settlement | Payments Stream | Security Platform |
| `customer-context/` | Customer profile and onboarding core | Customer Stream | Compliance Stream |
| `risk-context/` | Risk scoring and risk policies | Risk Stream | Lending + Payments |
| `compliance-context/` | Regulatory controls and evidence domain logic | Compliance Stream | Security Council |
| `integration-context/` | Kafka Connect Open Finance ACL & SMT plugins | Open Finance & Event Platform Stream | Security Platform |

## Shared Foundations

| Area | Scope | Primary Owner | Supporting Owner |
| --- | --- | --- | --- |
| `shared-kernel/` | Domain primitives and shared contracts | Architecture Board | Domain Streams |
| `shared-infrastructure/` | Common infrastructure adapters | Platform Engineering | Security + SRE |
| `common/` | Shared cross-cutting domain/infra/test utilities | Platform Engineering | Architecture Board |

## Service Runtime and Platforms

| Area | Scope | Primary Owner | Supporting Owner |
| --- | --- | --- | --- |
| `services/` | Deployable microservice implementations & Helm charts | Domain Streams (Open Finance & Core Banking) | Platform Engineering |
| `amanahfi-platform/` | Islamic banking, API gateway, and Digital Dirham CBDC modules | AmanahFi & CBDC Stream | Compliance + Security Platform |
| `masrufi-framework/` | Islamic finance framework modules | Masrufi Stream | Architecture Board |

## Contracts, Specifications, and Data Assets

| Area | Scope | Primary Owner | Supporting Owner |
| --- | --- | --- | --- |
| `api-contracts/` | Canonical OpenAPI 3.1 & AsyncAPI 3.0 specifications | API Governance + Architecture Board | Domain Streams |
| `features/` | Canonical Gherkin BDD feature specifications | Architecture Board + Quality Engineering | All Streams |
| `data/` | Sample datasets and governed schema fixtures | Data Platform | Domain Streams |
| `postman/` | Newman/Postman API contract and NFR collections | API Governance + Quality Engineering | Domain Streams |

## Infrastructure, Operations, and Security Controls

| Area | Scope | Primary Owner | Supporting Owner |
| --- | --- | --- | --- |
| `infrastructure/` | Canonical cloud Terraform & Kafka Connect IaC | Platform Engineering | DevSecOps Platform |
| `k8s/` | Kubernetes, OpenShift, Envoy, and Istio manifests | Platform Engineering | SRE + Security Platform |
| `docker/` | Local database initialization and container assets | Platform Engineering | DevSecOps Platform |
| `monitoring/` | Prometheus, Grafana, and SLO observability configs | SRE & Observability Platform | Platform Engineering |
| `production/` | Production compose/deployment reference baselines | SRE & Release Engineering | Platform Engineering |
| `security/` | Zero-trust service-mesh, Vault, and DB RLS policies | Security Platform | Compliance + SRE |

## Governance, Build, and Delivery Controls

| Area | Scope | Primary Owner | Supporting Owner |
| --- | --- | --- | --- |
| `.github/` | GitHub Actions CI/CD, CODEOWNERS, and PR templates | DevSecOps Platform | Architecture Board |
| `.githooks/` | Local pre-commit governance enforcement hooks | DevSecOps Platform | Architecture Board |
| `governance/` | Machine-readable topology, baseline, and ownership manifests | Architecture Board | DevSecOps Platform |
| `docs/` | Enterprise architecture, ADRs, audits, and runbooks | Architecture Board | All Streams |
| `artifacts/` | TDD red/green verification and compliance evidence | DevSecOps Platform | All Streams |
| `config/` | Lint, static analysis, and quality rule configurations | DevSecOps Platform | Architecture Board |
| `ci/` | Reusable CI/CD pipeline templates (Jenkins/GitLab) | DevSecOps Platform | Platform Engineering |
| `buildSrc/` | Shared Gradle build convention plugins | Build Platform | DevSecOps Platform |
| `gradle/` | Gradle Wrapper, version catalog, and build profiles | Build Platform | DevSecOps Platform |
| `scripts/` | Operational, migration, and verification shell scripts | Platform Engineering | DevSecOps Platform |
| `templates/` | Standardized bounded-context and service scaffolds | Platform Engineering | Architecture Board |
| `testing/` | Canonical SIT, UAT, security, and preprod test frameworks | Quality Engineering | All Streams |
| `tools/` | Governance validators (`validation`, `validation-node`) | DevSecOps Platform | Architecture Board |

## Duplicate and Legacy Folder Ownership Resolution (`ST-017` / `ELMS-10`)

Every legacy, duplicate, or transitional top-level directory is mapped below to an explicit accountable owner, canonical target directory, and non-destructive disposition (preserving 100% of existing tests and CI contract paths):

| Duplicate / Legacy Area | Classification | Primary Owner | Canonical Target | Disposition & Governance Policy |
| --- | --- | --- | --- | --- |
| `bankwide/` | Deprecated duplicate root | Platform Engineering | `common/`, `shared-infrastructure/` | Frozen (`README.md` only, `STRICT_DEPRECATED_ROOTS=true`); retire in Wave C |
| `bank-wide-services/` | Deprecated duplicate naming root | Platform Engineering | `common/`, `shared-infrastructure/` | Frozen (`README.md` only, `STRICT_DEPRECATED_ROOTS=true`); retire in Wave C |
| `loan-service/` | Deprecated legacy service root | Lending Stream | `loan-context/` | Frozen (`README.md` only, `STRICT_DEPRECATED_ROOTS=true`); retire in Wave C |
| `payment-service/` | Deprecated legacy service root | Payments Stream | `payment-context/` | Frozen (`README.md` only, `STRICT_DEPRECATED_ROOTS=true`); retire in Wave C |
| `infra/` | Duplicate IaC root (per-service Terraform) | Platform Engineering | `infrastructure/` | Coexisting Terraform modules referenced by DDD topology; consolidate into `infrastructure/` in Wave C |
| `api/` | Coexisting OpenAPI & route-contract root | API Governance + Domain Streams | `api-contracts/` | Active CI-enforced bounded-context/service OpenAPI specs; converge into `api-contracts/` |
| `contracts/` | Coexisting event JSON Schema root | Open Finance & API Governance Stream | `api-contracts/` | Active event schemas (`payment-submitted-v1`); converge into `api-contracts/` |
| `archive/` | Frozen historical snapshot | Architecture Board | `docs/` | Read-only historical retention; blocked for edits by `repo-governance-validator` |
| `temp-src/` | Frozen migration workspace | Architecture Board | `loan-context/` | Frozen (`README.md` + legacy `TestApplication.java`); blocked for edits; retire in Wave C |
| `src/` | Legacy monolith root source tree | Architecture Board | `loan-context/`, `customer-context/`, `payment-context/`, `risk-context/` | Disconnected from root Gradle `sourceSets`; extract remaining reference classes to bounded contexts |
| `simple-test/` | Frozen legacy test root | Quality Engineering | `testing/`, `loan-context/` | Frozen; test preserved (0-test-deletion gate); consolidate into canonical suites in Wave C |
| `standalone-test/` | Legacy zero-trust test root | Security Platform + Quality Engineering | `testing/`, `security/` | Frozen; test preserved (0-test-deletion gate); consolidate into canonical suites in Wave C |
| `tdd-test/` | Legacy lending TDD root | Lending Stream + Quality Engineering | `testing/`, `loan-context/` | Frozen; tests preserved (0-test-deletion gate); consolidate into canonical suites in Wave C |
| `test-plugin-compatibility/` | Build plugin compatibility module | Build Platform | `buildSrc/`, `testing/` | Active Gradle verification module (`include 'test-plugin-compatibility'`); owned by Build Platform |
| `.tmp_exec/` | Legacy transformation audit scratch | Architecture Board | `artifacts/` | Frozen markdown hash inventory; slated for RULE-GATE-04 retirement |
| `.tmp_fbx/` | Legacy topology inventory scratch | Architecture Board | `artifacts/` | Frozen FintechBankX doc inventory; slated for RULE-GATE-04 retirement |

## CODEOWNERS Alignment

All ownership entries in this document and [`governance/folder-ownership-mapping.yaml`](../../governance/folder-ownership-mapping.yaml) are strictly synchronized with [`.github/CODEOWNERS`](../../.github/CODEOWNERS). Running `bash tools/validation/validate-folder-ownership-mapping.sh` fails closed on any unmapped top-level directory, missing `CODEOWNERS` rule, invalid canonical target, or undocumented path.
