# ELMS-180 — PR #210 Build and Test CI Root-Cause Fix & Governance Record

- **Card**: `ELMS-180` (updating PR `#210` in place, branch `chore/elms-122-hygiene-contracts-readme`, base `master`)
- **Repository**: `COPUR/enterprise-loan-management-system`
- **UseCaseId**: `UC-ELMS-180` | **FeatureSetId**: `ELMS-FS-180` | **FeatureId**: `ELMS-F-180`
- **Gherkin**: `features/elms_hygiene_contracts_ci.feature`
- **ELMS-99 Isolation**: Zero `ELMS-99` audit files touched.

## Sizing (COSMIC / ISO 19761 — Clears `DEBT-LEND-717E08BB`)
- **Functional Size (COSMIC / ISO 19761)**: `9 CFP` (`FP1=4 CFP`, `FP2=4 CFP`, `FP3=1 CFP`)
- **Separate Squad Estimate (grooming/velocity-only)**: `5 SP` (Complexity Band `S2`)
- **Workspace & Repository Verified**: `COPUR/enterprise-loan-management-system` (`master`, PR `#210`).

## Root Causes Diagnosed & Fixed on PR #210 (`9993a33b`)
1. **`Build and Test` (`Run quality gates`) — Gradle Daemon OOM Kill (`daemon disappeared unexpectedly`)**:
   - Job `160577736758` ran `./gradlew --no-daemon --max-workers=1 check` on a 3 GB self-hosted container with `-Xmx1280m` (no `-Xmx768m` override and no `-Djunit.jupiter.execution.parallel.enabled=false`), causing the Linux OOM-killer to kill the Gradle daemon immediately after `:amanahfi-platform:api-gateway:test`.
   - **Fix**: Bounded `Run quality gates` in `.github/workflows/ci.yml` to `-Dorg.gradle.jvmargs="-Xmx768m -Xms128m -XX:MaxMetaspaceSize=256m -Dfile.encoding=UTF-8 -XX:+UseG1GC -XX:MaxGCPauseMillis=200" -Djunit.jupiter.execution.parallel.enabled=false` (matching `cbdc-cumulative-regression` and `validate-coverage-gates.sh`) AND switched all 7 workflow files to free visibility-safe runner selection (`ubuntu-latest` when public, `fromJSON(vars.CI_RUNNER_LABELS || '["self-hosted","linux","copur-free"]')` when private).
2. **`OSS Vulnerability Scan (Trivy)` (`Scan packaged dependencies`) — 5m Default Timeout (`context deadline exceeded`)**:
   - Job `160155966915` timed out after `6m55s` downloading the 974 MiB `trivy-java-db` against Trivy's 5m default timeout (`0` vulnerabilities in `package-lock.json`).
   - **Fix**: Added `--timeout 15m` to both Trivy scan steps in `.github/workflows/ci.yml` without altering `--severity CRITICAL --ignore-unfixed --exit-code 1`.
3. **`CodeQL` (`Analyze java-kotlin`) — Exit 137 SIGKILL on 3 GB Self-Hosted Runner**:
   - Job `160150333782` passed `--ram=4096` on a 3 GB runner (`Non-zero exit code 137`). Switching `.github/workflows/codeql.yml` to free visibility-safe runner selection routes public runs to 16 GB `ubuntu-latest`.
4. **Java 25 LTS Alignment**:
   - Updated `.github/workflows/lend-nightly-regression.yml` `JAVA_VERSION` from non-LTS `"26"` to Java `"25"` LTS.

## Red-First TDD & Locked Tests (`chmod 444`)
- **RED Commit**: `18f29543ded2a5ac9129393d80e37c7376be1918` (`node --test tools/validation-node/test/elms-180-pr210-ci-fix-locked.test.mjs` exited `1`: `2 pass, 2 fail`).
- **ELMS-180 Locked Test**: `tools/validation-node/test/elms-180-pr210-ci-fix-locked.test.mjs` (`chmod 444`, SHA-256 `8b153c81ba88f9477847dc927d1b7c25a4bb7feabc8faa899b77aee178dd27fe`).
- **ELMS-122 Locked Test (Unchanged)**: `tools/validation-node/test/elms-122-hygiene-contracts-locked.test.mjs` (`chmod 444`, SHA-256 `fe5c71ff49193b63d309c3448dda7aa04deafee9e0d2c42cbfe55014bacfbcf0`).
- **Runtime Dependencies**: Zero new runtime dependencies added; zero Redis added; zero tests deleted, skipped, or weakened.
