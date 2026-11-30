# Contributing

## Prerequisites

- Java 26
- Gradle Wrapper (`./gradlew`)
- GitHub account with repository access

## Development Flow

1. Sync from the protected primary branch (`master` during the current migration,
   with `main` as the target branch name).
2. Create a branch with prefix `codex/`:
   - `git checkout -b codex/<short-topic>`
3. Keep changes scoped and atomic.
4. Run local quality gates:
   - `./gradlew --no-daemon check`
5. Install local Git hooks (one-time per clone):
   - `bash tools/validation/install-git-hooks.sh`
6. Verify that the governance hook is active:
   - `git config --get core.hooksPath` must return `.githooks`
7. Push the topic branch, never the protected branch:
   - `git push -u origin codex/<short-topic>`
8. Open a pull request using `.github/pull_request_template.md`.

Direct pushes and force-pushes to `main`, `master`, `dev`, and `staging` are
prohibited. An emergency bypass requires an authorized administrator, a linked
incident or change record, successful quality gates, and a post-event review.

## Pull Request Requirements

- Linked issue or clear work item.
- All CI checks passing.
- Tests added/updated for behavior changes.
- No secrets or PII in code, logs, fixtures, or screenshots.
- CODEOWNERS review for owned paths.
- Repository structure policy followed:
  - `docs/architecture/REPOSITORY_STRUCTURE_POLICY.md`
  - `docs/architecture/MODULE_OWNERSHIP_MAP.md`

## Repository Governance Rules

1. Frozen paths by default:
   - `archive/`
   - `temp-src/`
   - `simple-test/`
2. Deprecated roots are documentation-only by default:
   - `bankwide/`
   - `bank-wide-services/`
   - `loan-service/`
   - `payment-service/`
3. Changes in `shared-kernel/` or `shared-infrastructure/` require ADR/decision updates.
4. Structural changes must update:
   - `DOCUMENTATION_INDEX.md`
   - Root `readme.md`
   - Relevant architecture docs
5. CI enforces baseline repository governance checks via:
   - `tools/validation/validate-repo-governance.sh`
6. Local pre-commit enforces staged governance checks via:
   - `.githooks/pre-commit` (installed by `tools/validation/install-git-hooks.sh`)

## Commit Message Style

Use Conventional Commits:

- `feat: ...`
- `fix: ...`
- `refactor: ...`
- `docs: ...`
- `build: ...`
- `test: ...`
- `ci: ...`

Scopes are encouraged for bounded-context changes, for example
`feat(open-finance): add transactional outbox relay`.

## Commit and Push Verification

Before creating a commit:

1. Confirm the current branch is a topic branch:
   - `git branch --show-current`
2. Review the staged scope and ensure generated files, credentials, PII, and
   unrelated changes are absent:
   - `git diff --cached --stat`
   - `git diff --cached --check`
3. Run `./gradlew --no-daemon check` and retain the successful output with the
   change evidence.
4. Commit using Conventional Commits. In regulated mode, use a verified signed
   commit and confirm it with `git log --show-signature -1`.
5. Push only the topic branch and open a PR. Required checks and approvals must
   complete successfully before merge.

After merge, verify that the protected branch contains the reviewed commit and
that CI and CodeQL are successful. A clean local worktree or a successful push
does not substitute for branch protection, review, or required status checks.

## Security and Responsible Disclosure

- Do not open public issues for vulnerabilities.
- Follow `.github/SECURITY.md` for private disclosure.
