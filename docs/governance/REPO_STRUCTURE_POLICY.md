# ELMS Repository Structure Policy & Naming Standards

- **Card**: `ELMS-9` | **Backlog Story**: `ST-016` (EP-007)
- **UseCaseId**: `UC-ELMS-01` | **FeatureSetId**: `ELMS-FS-GOV-01` | **FeatureId**: `ELMS-F-GOV-01`
- **WorkflowIdPattern**: `/lend/repo-structure-policy/repo-hygiene-governance/mvp-1/naming-standards/v01/validate-repo-structure`
- **Machine-Readable Policy**: [`governance/repo-structure-policy.yaml`](../../governance/repo-structure-policy.yaml)
- **CI Gate**: `.github/workflows/ci.yml` (`repository-governance` -> `npm run test:governance:coverage --prefix tools/validation-node` + `tools/validation/validate-repo-structure-policy.sh`)

## 1. Purpose
This policy defines the canonical top-level directory structure, naming conventions, and hygiene rules for `COPUR/enterprise-loan-management-system`. It prevents ad-hoc folder sprawl, enforces consistent DDD bounded-context and service naming, and establishes the explicit legacy/duplicate folder registry that unblocks **ST-017** (ownership mapping and consolidation).

## 2. Canonical Directory Topology

| Category | Convention | Approved Directories |
| --- | --- | --- |
| **Bounded Contexts** | `<domain>-context` (kebab-case) | `compliance-context`, `customer-context`, `integration-context`, `loan-context`, `open-finance-context`, `payment-context`, `risk-context` |
| **Platform & Frameworks** | kebab-case | `amanahfi-platform`, `masrufi-framework`, `bank-wide-services` |
| **Microservices** | `services/<service-name>` | `services` |
| **Shared Libraries** | kebab-case | `common`, `shared-infrastructure`, `shared-kernel` |
| **API & Contracts** | kebab-case | `api`, `contracts`, `data`, `postman` |
| **Governance & Docs** | kebab-case | `docs`, `governance`, `artifacts` |
| **Infrastructure & Ops** | kebab-case | `ci`, `config`, `docker`, `infrastructure`, `k8s`, `monitoring`, `production`, `security` |
| **Build, Scripts & Tooling** | kebab-case (except Gradle `buildSrc`) | `build`, `buildSrc`, `gradle`, `scripts`, `templates`, `testing`, `tools` |

## 3. Naming Standards
1. **Top-level directories** MUST use lowercase `kebab-case` (`^[a-z0-9]+(-[a-z0-9]+)*$`), with the sole Gradle-mandated exception of `buildSrc` and hidden dot-directories (`.git`, `.github`, `.githooks`, `.gradle`).
2. **Bounded contexts** MUST use the `-context` suffix (e.g., `loan-context`, `payment-context`) with layered submodules (`*-domain`, `*-application`, `*-infrastructure`).
3. **Standalone services** under `services/` MUST use lowercase `kebab-case` (e.g., `openfinance-consent-authorization-service`).
4. **Prohibited root files**: Temporary backups and OS/editor swap files (`*.bak`, `*.orig`, `*.swp`, `.DS_Store`, `Thumbs.db`) MUST NOT be committed at the repository root.

## 4. Legacy & Duplicate Folder Registry (Unblocks ST-017)
The following pre-existing top-level directories are explicitly grandfathered under `ST-016` and MUST be mapped, consolidated, or retired in **ST-017** without adding new ones:

| Legacy / Duplicate Directory | Canonical Target | Resolution Story |
| --- | --- | --- |
| `bankwide` | `bank-wide-services` | `ST-017` |
| `infra` | `infrastructure` | `ST-017` |
| `loan-service` | `loan-context` | `ST-017` |
| `payment-service` | `payment-context` | `ST-017` |
| `archive` | Archive / retire | `ST-017` |
| `simple-test`, `standalone-test`, `tdd-test`, `test-plugin-compatibility` | `testing` | `ST-017` |
| `temp-src`, `src` | Bounded-context modules | `ST-017` |

## 5. CI Enforcement
Every pull request and push runs `bash tools/validation/validate-repo-structure-policy.sh` via the `repo-structure-policy` job in `.github/workflows/ci.yml`. Any unapproved top-level directory, naming violation, prohibited root file, or missing policy artifact fails CI.
