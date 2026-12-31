# ELMS-8 (`ST-006`) — RFC 9449 / FAPI 2.0 DPoP Conformance Test Suite in CI & Gate B Audit Record

- **Card**: `ELMS-8` | **Backlog Story**: `ST-006` (`EP-002` DPoP Enforcement, P0, depends on `ST-004` / PR `#152`)
- **Family**: `CBDC` | **Repository**: `COPUR/enterprise-loan-management-system`
- **UseCaseId**: `UC-CBDC-BACKLOG` | **FeatureSetId**: `CBDC-FS-BACKLOG` | **FeatureId**: `CBDC-F-8`
- **Gherkin Specification**: [`features/backlog/elms_8.feature`](../../features/backlog/elms_8.feature)
- **CI Workflow Gate**: `.github/workflows/ci.yml` (`dpop-conformance` job gating `build-and-test`)
- **Conformance Runner & Deterministic Reporter**:
  - [`tools/validation/validate-dpop-conformance.sh`](../../tools/validation/validate-dpop-conformance.sh)
  - [`tools/validation-node/src/bin/dpop-conformance-report.mjs`](../../tools/validation-node/src/bin/dpop-conformance-report.mjs)
- **Locked RED-First Tests (`chmod 444`)**:
  - [`amanahfi-platform/api-gateway/src/test/java/com/amanahfi/gateway/security/DpopRfc9449ConformanceTest.java`](../../amanahfi-platform/api-gateway/src/test/java/com/amanahfi/gateway/security/DpopRfc9449ConformanceTest.java) (SHA-256 `c984b92e7441140814b7245b28e2a6d6e44b675a1cb7d5da58380cba2eab9701`)
  - [`tools/validation-node/test/elms-8-dpop-conformance-locked.test.mjs`](../../tools/validation-node/test/elms-8-dpop-conformance-locked.test.mjs) (SHA-256 `c68063707250a7232e1c076379a25e307a3fccf426920c2095a751d4b1d18a81`)

## 1. Functional Sizing (COSMIC / ISO 19761)
- **FP1** Card intake and specification: `1 E + 1 R + 0 W + 1 X = 3 CFP`
- **FP2** RFC 9449 conformance suite, gateway defect fixes, and fail-closed CI gate: `1 E + 2 R + 1 W + 1 X = 5 CFP`
- **Total Functional Size**: `8 CFP` (`2 E + 3 R + 1 W + 2 X`)
- **Separate Squad Estimate (grooming/velocity-only)**: `3 SP` (Band `S3`)

## 2. RFC 9449 Conformance Matrix & Gateway Security Fixes
Executing the RED-first RFC 9449 conformance suite (`16` conformance assertions) uncovered and remediated three RFC 9449 compliance gaps in `amanahfi-platform/api-gateway`:
1. **RFC 9449 §4.3(1) — Multiple `DPoP` HTTP Request Headers**: `DPoPValidationFilter` previously read only `getFirst("DPoP")`, silently ignoring additional `DPoP` headers. Remediated to inspect all `DPoP` header values and fail closed with `401 Unauthorized`, `WWW-Authenticate: DPoP error="invalid_dpop_proof"`, fresh `DPoP-Nonce`, audit event, and failure metric.
2. **RFC 9449 §4.2 — `htu` Claim Must Omit Query and Fragment**: `DPoPTokenValidator` previously stripped query/fragment components during URI normalization instead of rejecting proofs containing `?` or `#` in `htu`. Remediated to reject any `htu` containing `?` or `#` fail-closed before normalization while continuing to ignore query strings on the HTTP request target URI per RFC 9449 §4.3(9).
3. **RFC 9449 §4.2 — Explicit Private-Key-in-JWK Diagnostic**: `DPoPTokenValidator` previously masked Nimbus's `Non-public key in jwk header parameter` parse exception as a generic format error. Remediated to emit explicit `"DPoP jwk header must not contain private key material"` rejection semantics.
4. **Full Conformance Matrix Verified (16/16)**:
   - Asymmetric algorithms (`ES256`, `ES384`, `ES512`, `RS256`, `PS256`) accepted; `alg=none`, symmetric `HS256`, wrong `typ`, and private key fields in `jwk` rejected.
   - HTTP methods `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, scheme/host case and default port normalization, query-string exclusion on request URI, and `htu` query/fragment rejection.
   - Access token binding (`ath` SHA-256, `cnf.jkt` RFC 7638 thumbprint match, unsupported `Basic` scheme rejection).
   - Replay cache `(jkt, jti)` enforcement, `iat` freshness window, server-issued `DPoP-Nonce` challenge + rotation, and forged `X-DPoP-*` header stripping with audit & metrics.

## 3. Gate B Debt Clearance Traceability
This audit record and accompanying PR evidence address the Gate B quality criteria attached from Dependabot PR `#224` (`DEBT-CBDC-E6DB4CF8`, `DEBT-CBDC-B12DD969`, `DEBT-CBDC-5E2B12F1`):
- **CI Verification (`gate_b:ci_failed`)**: Full GitHub Actions workflow (including the new `dpop-conformance` gate on free visibility-safe runners, `Build and Test`, `Coverage Gates`, `CBDC Cumulative Regression`, and `CodeQL`) passes green on this PR; Dependabot runner policy was remediated on `master` in PR `#232` and `#233`.
- **Independent Audit (`gate_b:independent_audit_missing`)**: Committed as this independent audit record (`docs/audit/ELMS-8-DPOP-CONFORMANCE-AUDIT.md`) alongside deterministic JSON/Markdown CI conformance artifacts and gateway `DPOP_VALIDATION_FAILED` audit event assertions.
- **Coverage >= 85% (`gate_b:coverage_below_85`)**: Verified `:amanahfi-platform:api-gateway:check` (`jacocoTestCoverageVerification` >= 85% LINE) and `tools/validation-node` coverage for `dpop-conformance-report.mjs` (> 95% LINE).
