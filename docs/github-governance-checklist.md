# GitHub Governance Checklist (Aligned with GitHub Docs)

This repository now contains standards files and workflows, but some controls must still be set in GitHub repository settings.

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
7. Enforce signed commits (optional but recommended for regulated environments).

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
