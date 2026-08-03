# GitHub Organization Project Portfolio

Date: 2026-08-03

Organization: `fintechbankx`

Authority: `docs/GENERAL_BACKLOG.md`, `governance/github/program-projects.json`, repository history and current evidence trackers

## 1. Decision

The organization uses one portfolio project and four private execution projects. The execution projects partition all 15 canonical epics and 54 canonical stories exactly once. Project `#1` remains the architecture, repository-extraction and production-readiness portfolio; Projects `#2` through `#5` own delivery execution.

EP-015 stories also appear in Project `#1` as ADM portfolio items. Their Project `#5` entries are the execution representation of the same canonical story IDs, not a second source of requirements. `docs/GENERAL_BACKLOG.md` remains the source of story scope and estimates.

## 2. Project Register

| Project | Role | Epic scope | Items | Evidence-derived status |
|---|---|---|---:|---|
| [#1 Open Finance DDD Microservices Transformation](https://github.com/orgs/fintechbankx/projects/1) | Portfolio and cutover governance | Repository topology plus ADM transition | 46 | 34 repository gates plus 12 ADM portfolio entries |
| [#2 Security, Identity and Compliance Delivery](https://github.com/orgs/fintechbankx/projects/2) | Execution | EP-001, EP-002, EP-003, EP-004, EP-013 | 14 | 14 Backlog |
| [#3 Platform, Observability and API Governance Delivery](https://github.com/orgs/fintechbankx/projects/3) | Execution | EP-005, EP-006, EP-007, EP-008, EP-009, EP-011, EP-012 | 16 | 16 Backlog |
| [#4 Resilience and Cell Architecture Delivery](https://github.com/orgs/fintechbankx/projects/4) | Execution | EP-010, EP-014 | 12 | 11 Backlog; ST-039 In Progress |
| [#5 Open Finance Event Integration Delivery](https://github.com/orgs/fintechbankx/projects/5) | Execution | EP-015 | 12 | 8 Backlog; ST-043, ST-045, ST-053 and ST-054 Ready |

All five projects are private. Every execution item has `Epic`, `Priority`, `Owning Team`, `Estimate`, `Dependencies`, `Delivery Gate`, `Risk` and `Target` metadata. All 54 execution-item `Delivery Gate` values are `Not Started`.

## 3. Derivation Rules

1. Epic and story identity, title, priority, estimate and dependencies come from `docs/GENERAL_BACKLOG.md`.
2. Epic ownership supplies the initial accountable team label until a named team accepts the work.
3. Every EP-001 through EP-015 is assigned to exactly one execution project.
4. Every ST-001 through ST-054 is consequently assigned to exactly one execution project.
5. Status defaults to `Backlog`; a higher status requires a current evidence file in the manifest.
6. Historical reports may inform status but cannot independently mark a story `Done` or advance a delivery gate.
7. Project draft items are planning records. They do not authorize source extraction, credentials, production data, traffic, releases or cutover.

## 4. History Reconciliation

The status policy deliberately resolves conflicting repository history conservatively:

- Older project reports contain broad production-ready and completion claims against earlier Java, Spring and repository baselines. Those claims are retained as historical evidence, not imported as current `Done` states.
- ST-039 is `In Progress` because its current tracker still has staging/prod-dr drills, runtime isolation proof and governance approval open.
- ST-043, ST-045, ST-053 and ST-054 are `Ready` only because the 2026-08-03 ADM backlog identifies them as architecture-ready for planning.
- The remaining 49 stories stay in `Backlog` until owners attach current acceptance evidence.

Relevant history includes the Java 25/Spring Boot 4.1 baseline, DDD organization topology, repository provisioning, portfolio assignment, UAE standards ownership, Kafka/Debezium analysis and ADM closure commits. Git history is supporting evidence; the manifest and canonical backlog remain the repeatable control inputs.

## 5. Workflow Controls

The shared status workflow is:

`Backlog -> Ready -> In Progress -> Review -> Gate -> Done`

Movement rules:

- `Ready`: owner, dependencies, acceptance criteria and current architecture/security context are sufficient for commitment review.
- `In Progress`: an accountable team and active execution evidence exist.
- `Review`: implementation and required test evidence are available.
- `Gate`: human architecture, security, privacy, operations or cutover decision is pending.
- `Done`: acceptance evidence is complete and required human approval is recorded.

`Delivery Gate` is independent from workflow status. A story may be `Done` as planning or engineering work while production delivery remains `Not Started`.

## 6. Reconciliation

```bash
npm --prefix tools/validation-node test

node tools/validation-node/src/bin/github-ddd-topology.mjs program-projects \
  --org fintechbankx \
  --confirm-org fintechbankx
```

Initial reconciliation created Projects `#2` through `#5` and 54 items. The second reconciliation reported `created 0` for every project, proving duplicate-free convergence for the current project sizes.

## 7. Remaining Governance Actions

1. Product and engineering owners must accept story ownership and estimates before sprint commitment.
2. Organization owners must close the GitHub plan, ruleset, code-security and organization-wide 2FA blockers.
3. Each project needs named primary and backup maintainers instead of bootstrap-only ownership.
4. Current evidence must replace stale historical completion claims before any item advances.
5. Production cutover remains governed by Project `#1` and service-specific architecture, reconciliation, security and rollback evidence.
