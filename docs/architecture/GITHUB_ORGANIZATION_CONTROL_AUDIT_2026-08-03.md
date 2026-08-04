# GitHub Organization Control Audit

Date: 2026-08-04 (supersedes the 2026-08-03 evidence snapshot in place)

Organization: `fintechbankx`

Authority: `governance/github/organization-topology.yaml` and ADR-017

## Decision

All 34 repository shells in the approved DDD topology plus the special `.github` organization-profile repository are administratively provisioned and governed within the capabilities of the current GitHub Free plan. Their READMEs and all five GitHub Project READMEs are reconciled from local authority and verified byte-for-byte. This does not authorize source extraction, implementation pull requests, credentials, data, traffic, releases, or production cutover. Those activities remain blocked until the subscription, security, ownership, and 2FA gates below are closed.

## Control Results

| Control | Result | Evidence |
|---|---|---|
| Organization owner and API access | PASS | `COPUR` is an active organization admin and authenticated `gh` access succeeds |
| Default repository permission | PASS | `none` |
| Member repository creation | PASS | Public, private, and general member creation disabled |
| Web commit signoff | PASS | Required at organization level |
| Organization teams | PASS | 11 manifest teams exist; each contains bootstrap maintainer `COPUR` |
| Repository topology | PASS | All 34 repository shells are private and non-empty with default branch `main`: 13 in Wave 0 and 21 in Waves 1-5 |
| Ownership | PASS | Owning team has write; `architecture-governance` has scoped CODEOWNERS review access |
| Merge policy | PASS | Squash only; merge commits and rebase merge disabled; merged branches deleted |
| Repository metadata | PASS | README, `OWNERSHIP.yaml`, CODEOWNERS, security policy, PR template, Dependabot, ADR root |
| Organization profile | PASS | Private `fintechbankx/.github` repository created with governed root and member-visible `profile/README.md` catalogue |
| README reconciliation | PASS | All 34 DDD repository READMEs and both organization-profile README files match the generated authority with `mismatches=0`; all state source authority and `Cutover Gate: Not Started` |
| Governance workflow | PASS | `ci/governance` baseline uses official `actions/checkout@v7`; representative run succeeded |
| Idempotent reconciliation | PASS | Full-topology provisioning converged; the latest UAE standards metadata pass reported `initialized 0; updated 0` across all 18 Open Finance repositories and 11 teams |
| Standards use-case traceability | PASS | UC001-UC015 have one primary owner across 14 standards-facing services; missing, duplicate and unknown IDs fail topology validation; README and `OWNERSHIP.yaml` metadata are reconciled across all 18 Open Finance repositories |
| Dependency response | PASS | The generated checkout v6 update PRs were superseded by the v7 reconciliation; no Dependabot PR remains open |
| Project workflow | PASS | Backlog, Ready, In Progress, Review, Gate, Done |
| Project governance fields | PASS | Wave, Bounded Context, Repository Type, Owning Team, Cutover Gate, Risk, Target |
| Project views | PASS | Portfolio Roadmap, Service Extraction Board, Regulatory Readiness, Team Workload, Cutover Dashboard |
| Project linkage | PASS | All 34 repositories and all 11 teams are linked to Project `#1` |
| Project READMEs | PASS | Portfolio Project `#1` and execution Projects `#2` through `#5` match the governed README authority with `mismatches=0` |
| Portfolio assignment | PASS | All 34 topology repositories have Project items with Status, Wave, Bounded Context, Repository Type, Owning Team, Cutover Gate, Risk, and Target; repeat execution created 0 duplicate items |
| ADM transition backlog | PASS | Project `#1` contains the 12 governed `ST-043` through `ST-054` implementation items in addition to the 34 repository portfolio items; all 12 carry ownership, wave, risk and target metadata, remain at `Cutover Gate: Not Started`, and repeat synchronization created 0 duplicate items |
| Execution project portfolio | PASS | Private Projects `#2` through `#5` partition EP-001 through EP-015 and ST-001 through ST-054 exactly once in a 14/16/12/12 split; every item has governed planning metadata and `Delivery Gate: Not Started`; repeat reconciliation created 0 duplicate items |
| Vulnerability alerts and automated fixes | PASS | Enablement API completed for all 34 DDD repositories and the `.github` profile repository |
| Production authority | BLOCKED | Repository shells contain governance scaffolding only; no service source, history, credentials, data, event authority, or traffic has moved from the monorepo |
| Private repository rulesets | BLOCKED | GitHub API returns `403 Upgrade to GitHub Team to enable this feature` |
| CodeQL, secret scanning, push protection | BLOCKED | Private-repository enforcement requires the appropriate GitHub Team/Enterprise security capability |
| Organization 2FA requirement | BLOCKED | Current organization setting is disabled; enable only after every member is verified to use 2FA |

## Mandatory Gates Before Source Extraction

1. Upgrade `fintechbankx` to GitHub Team or Enterprise.
2. Verify 2FA for every member, retain at least two organization owners, and enable the organization-wide 2FA requirement.
3. Apply the `main` and immutable release-tag rulesets from the approved HLD.
4. Require CODEOWNERS review, two approvals, stale-review dismissal, conversation resolution, linear history, and the approved CI/security/contract checks.
5. Enable CodeQL, secret scanning, push protection, dependency review, SBOM, provenance, and artifact-signing controls supported by the selected plan.
6. Replace the single bootstrap maintainer with named primary and backup maintainers for every team.
7. Verify Project view grouping in the UI, because the view-creation API supports layout and filters but not every grouping option.

## Reproduction

```bash
npm --prefix tools/validation-node test
npm --prefix tools/validation-node run topology:validate

node tools/validation-node/src/bin/github-ddd-topology.mjs govern \
  --waves 0,1,2,3,4,5 \
  --org fintechbankx \
  --confirm-org fintechbankx

node tools/validation-node/src/bin/github-ddd-topology.mjs adm-backlog \
  --org fintechbankx \
  --confirm-org fintechbankx

node tools/validation-node/src/bin/github-ddd-topology.mjs program-projects \
  --org fintechbankx \
  --confirm-org fintechbankx
```

The `govern` command is idempotent for organization settings, teams, Project fields/views, repository settings, and managed baseline files. The `adm-backlog` command is idempotent for the 12 governed transition items and their Project metadata. The `program-projects` command is idempotent for Projects `#2` through `#5` and their 54 execution items. `govern` returns exit code `2` while mandatory external gates remain blocked.
