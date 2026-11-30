# GitHub Governance Checklist (Aligned with GitHub Docs)

This repository contains standards files and workflows, but repository files do
not enforce GitHub-side controls by themselves. The settings in this document
must be configured and periodically verified against the live repository.

## Current enforcement audit (2026-08-03)

Audit target: commit
`ffe83796de33eef144894bbf3466d6f571173899` on `master`.

| Control | Expected rule | Observed evidence | Result |
|---|---|---|---|
| Topic branch and PR | Changes use `codex/*`; protected branches accept PR merges only | Commit was pushed directly to `master`; no PR or review gate was used | Fail |
| GitHub branch enforcement | `master` is protected during migration | GitHub branch-protection API returned `Branch not protected`; repository rulesets API returned an empty list | Fail |
| Scoped, atomic change | Commits remain independently reviewable | 266 files changed with 12,845 insertions and 679 deletions | Fail |
| Commit message | Conventional Commit | `feat(open-finance): productionize event-driven provider services` | Pass |
| Local governance hook | `core.hooksPath=.githooks` | `core.hooksPath` was unset; only the Git LFS pre-push hook was active | Fail |
| Signed commit (regulated mode) | Commit has a verifiable signature | `git log --show-signature` reported no signature and no signing key was configured | Fail |
| Required quality gates | Local `check`, CI, dependency review, and CodeQL succeed before merge | The post-push local `check` could not resolve versionless Testcontainers and Rest Assured dependencies; the push-triggered CI run failed; `Dependency Review`, `Build and Test`, and `Architecture Scorecard` were skipped | Fail |
| Secret and PII hygiene | No secrets or PII enter source control | `Anonymity and Secret Hygiene Baseline` and repository governance checks passed | Pass |

The failed CI run is
<https://github.com/COPUR/enterprise-loan-management-system/actions/runs/30786210777>.
Its failing jobs were `ST-039 Drill Artifact Pack`, `OpenAPI Runtime Contract
Drift (Service Modules)`, `Cell A Zero-Trust Policy Baseline`, and `Supply Chain
Baseline (SBOM + Signing + Provenance)`. CodeQL run
<https://github.com/COPUR/enterprise-loan-management-system/actions/runs/30786210693>
was still in progress when this audit evidence was captured.

The required local command `./gradlew --no-daemon check` was also run after the
push and failed before test execution because `shared-infrastructure` declared
Testcontainers and Rest Assured test dependencies without resolvable versions.
This after-the-fact execution is evidence of the failed gate; it does not satisfy
the requirement to pass the gate before commit and PR review.

Do not rewrite or force-push `master` to conceal this exception. Preserve the
commit as audit evidence, remediate the failed checks through a reviewed topic
branch, and activate the controls below before the next protected-branch merge.

## Repository files now in place

- `.github/CODEOWNERS`
- `.github/SECURITY.md`
- `.github/SUPPORT.md`
- `.github/dependabot.yml`
- `.github/codeql/codeql-config.yml`
- `.github/release.yml`
- `.github/pull_request_template.md`
- `.github/ISSUE_TEMPLATE/*`
- Workflows:
  - `.github/workflows/ci.yml`
  - `.github/workflows/codeql.yml`
  - `.github/workflows/release.yml`
  - `.github/workflows/ci-docs-steady-state.yml`
  - `.github/workflows/branch-protection-matrix.yml`

## Required repository settings (manual in GitHub UI)

1. Protect the primary branch (`main`, or `master` during migration):
   - Require pull request before merging
   - Require approvals
   - Dismiss stale approvals on new commits
   - Require conversation resolution
   - Require status checks (CI, CodeQL, dependency review)
   - Restrict force-push and deletion
   - Require linear history (recommended)
   - Require deployments to succeed before merge (if environments are configured)
2. Protect `dev` with the same policy (integration branch).
3. Protect `staging` with deployment-gate focused policy.
4. Configure repository rulesets for `main|master`, `dev`, and `staging` to enforce:
   - PR-only merges
   - Required status checks
   - Code scanning enabled
   - Restriction of bypass permissions to repository administrators only
5. Enable:
   - Dependabot alerts
   - Dependabot security updates
   - Secret scanning
   - Push protection for secrets
   - Private vulnerability reporting
6. Recommended default branch is `main` (allow `master` only as an explicit transition alias).
7. Enforce signed commits for regulated-mode branches and release tags.

## Required status checks to add in branch protection/rulesets

### Minimum required checks (all protected branches)

1. `Build and Test`
2. `Dependency Review`
3. `Analyze` (CodeQL v4 Java no-build analysis with security-extended and security-and-quality queries)

These checks must be required on all protected matrix branches:
- `main` (or `master` while transition is active)
- `dev`
- `staging`

### Regulated-mode recommended required checks

1. `Repository Governance`
2. `Anonymity and Secret Hygiene Baseline`
3. `OpenAPI SemVer Compatibility`
4. `Provider Consumer Contract Compatibility`
5. `API Catalog and Route Governance`
6. `Security Event Contract Compatibility`
7. `Strict mTLS Baseline`
8. `Dependency Resilience Baseline`
9. `Cache Degraded-Mode Baseline`
10. `Supply Chain Baseline (SBOM + Signing + Provenance)`
11. `OpenAPI Runtime Contract Drift`
12. `Schema Contract Data Model`
13. `OpenAPI Runtime Contract Drift (Service Modules)`
14. `Architecture Scorecard`

### Scheduled governance audits (not PR blockers)

1. `CI Docs Steady-State Audit` (scheduled weekly via cron)
2. `Branch Protection Matrix Audit` (scheduled weekly via cron)

## Branch and PR standards

1. Require conventional commits for merge readiness.
2. Require linked issue in PR template completion.
3. Require CODEOWNERS review for protected paths.
4. Enforce release tag governance in release workflow:
   - Tag format `v<major>.<minor>.<patch>`
   - `build.gradle` version must equal tag version (without `v`)
   - `CHANGELOG.md` must contain the corresponding release heading.

## Enforcement activation and verification

1. Create an active ruleset for `master` immediately; retain the equivalent
   `main` rule when the default-branch migration occurs.
2. Require PRs, CODEOWNERS review, resolved conversations, signed commits,
   linear history, and the status checks listed above.
3. Disable force-pushes and branch deletion. Limit emergency bypass to named
   administrators and require an incident or change record for every bypass.
4. Install and verify local governance hooks in each clone:
   - `bash tools/validation/install-git-hooks.sh`
   - `test "$(git config --get core.hooksPath)" = ".githooks"`
5. Validate live enforcement after every settings change:
   - `gh api repos/COPUR/enterprise-loan-management-system/branches/master/protection`
   - `gh api repos/COPUR/enterprise-loan-management-system/rulesets`
6. Treat a missing protection response, an empty ruleset list, skipped required
   check, unsigned commit, or direct protected-branch push as a control failure.
7. Capture the PR, approvals, commit signature, and successful workflow URLs in
   the release or change record for regulated deployments.

## Recommended labels to create

- `bug`
- `enhancement`
- `security`
- `documentation`
- `ci`
- `breaking-change`
- `skip-changelog`

## Operational cadence

1. Review Dependabot PRs weekly.
2. Review CodeQL alerts daily.
3. Review security advisories and triage within 2 business days.

## GitHub docs references

- Managing branch protection rules: <https://docs.github.com/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches>
- About rulesets: <https://docs.github.com/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/about-rulesets>
- Security policy file: <https://docs.github.com/code-security/getting-started/adding-a-security-policy-to-your-repository>
- Code owners: <https://docs.github.com/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/about-code-owners>
- Dependabot configuration: <https://docs.github.com/code-security/dependabot/working-with-dependabot/dependabot-options-reference>
- Code scanning with CodeQL: <https://docs.github.com/code-security/code-scanning/introduction-to-code-scanning/about-code-scanning-with-codeql>
- Dependency review action: <https://github.com/actions/dependency-review-action>
- About issue and PR templates: <https://docs.github.com/communities/using-templates-to-encourage-useful-issues-and-pull-requests>
