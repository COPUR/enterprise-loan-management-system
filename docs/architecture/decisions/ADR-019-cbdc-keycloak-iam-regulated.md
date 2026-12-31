# ADR-019: Keycloak IAM for CBDC Wallets (Authentication, RBAC, Resource Ownership, Step-up)

- **Status:** Proposed. Cards may build on this design; final acceptance waits for a working identity flow.
- **Date:** 2026-12-09
- **Context:** `COPUR/enterprise-loan-management-system` (`amanahfi-platform/cbdc-journeys`), builds on PR #160 (CB-J4-P2P) and ADR-018
- **Architecture:** [`docs/architecture/CBDC_KEYCLOAK_IAM_ARCHITECTURE.md`](https://github.com/COPUR/enterprise-loan-management-system/blob/f92a0e58898dad5ffabdbe9db13c0ef8f5aed42c/docs/architecture/CBDC_KEYCLOAK_IAM_ARCHITECTURE.md)
- **Related:** [`KEYCLOAK_FAPI_DISTRIBUTED_CONSENT_ARCHITECTURE.md`](../KEYCLOAK_FAPI_DISTRIBUTED_CONSENT_ARCHITECTURE.md), ADR-004 (OAuth 2.1), ADR-006 (zero trust)

## Context and problem

The CBDC journeys service already verifies FAPI 2.0 style DPoP-bound JWTs, but trust is a static list of public keys and
authorization is scope-only. Scopes say what a *client* may do; they do not say *whose* wallet a person may touch, and
they cannot express segregation of duties, MFA for staff or step-up for high-value payments. A regulated
central-bank-money product needs an identity provider with auditable roles, owner-based access and strong customer
authentication. The repository owner decided on 9 Dec 2026: **a wallet is a non-shareable value object with exactly one owner (JWT `sub`), and access is RBAC.**

## Decision

1. **Keycloak is the identity provider** (version 26.8.2, image pinned by digest). One realm, `cbdc`, held as code in
   `amanahfi-platform/cbdc-journeys/iam/keycloak/realm-cbdc.json`. The file holds no secrets, users or keys: client
   secrets and URLs are `${ENV}` placeholders resolved at import from the vault/env.
2. **Three CBDC clients plus the release dashboard.** `cbdc-wallet-api` is the confidential resource server and holds the Authorization Services model.
   `cbdc-wallet-app` is a public web/mobile client using the authorization code flow with PKCE S256, PAR required and
   DPoP-bound tokens, with no password grant or implicit flow. `cbdc-internal-services` is a service account that
   authenticates with `private_key_jwt` and gets DPoP-bound tokens. The realm client policy `cbdc-fapi-2-dpop` applies
   Keycloak's built-in `fapi-2-dpop-security-profile` to clients marked `cbdc.fapi2=true`.
   `release-dashboard` (`CBDC_IAM_DASHBOARD_CLIENT_ID`) is the local orchestrator dashboard: a public OIDC client with
   the authorization code flow, PKCE S256 and PAR, an exact redirect URI (`CBDC_IAM_DASHBOARD_REDIRECT_URI`, wildcards
   rejected by the loader) and `fullScopeAllowed=false`. Its client roles are `viewer` and `release-manager`
   (`release-manager` includes `viewer`), assigned through the groups `release-viewers` and `release-managers`. It gets no
   wallet roles, scopes or API audience. It is also the baseline's example of a non-CBDC project adopting the realm.
3. **Roles.** The realm duty roles are `wallet-owner`, `cbdc-operator`, `cbdc-auditor` (read-only) and `cbdc-admin`.
   They are composites of fine-grained client roles on `cbdc-wallet-api` (`wallet.read`, `wallet.transfer`,
   `outbox.read`, `audit.read`). Roles are assigned through groups (`customers`, `cbdc-operations`, `cbdc-audit`,
   `cbdc-iam-admins`), never directly. `cbdc-admin` has no data permissions.
4. **One authorization port.** `CbdcAuthorizationPort` is called by every inbound adapter. `KeycloakRoleConverter` reads
   `realm_access.roles` and `resource_access.cbdc-wallet-api.roles`, and the guard builds a `CbdcSubject` (sub, roles, acr).
5. **The policy decision point runs locally, in-process.** `CbdcAccessPolicy` is a pure, unit-tested function over the
   claims of a token that has already been validated against the realm JWKS, plus `WalletOwnership`. Keycloak
   Authorization Services carry the same model (resources `wallet` and `outbox`; scopes `wallet:read`,
   `wallet:transfer` and `outbox:read`; role and `acr` regex policies; scope permissions). It is kept as the
   **optional** central PDP for UMA and permission tickets, for example for delegated or third-party access later.
   - Why local: the transfer path stays free of an extra network hop to the IdP, and an IdP slowdown cannot block payment
     authorization once a token is valid.
   - Why local: ownership is a ledger fact, which Keycloak does not own.
   - Why local: decisions are deterministic and fully testable.
6. **Ownership and segregation of duties.**
   - **Ownership:** `WalletOwnership` is final and immutable, with exactly one owner and no share, add or transfer operation.
     Zero or several owner candidates fail closed. Until #160 stores the owner on the wallet aggregate, the owner is the
     subject on the approved CB-J1 wallet-opening audit record.
   - **No funds movement by staff:** staff roles (operator, auditor, admin) can never move funds (`sod_staff_cannot_move_funds`).
   - **One duty per person:** a customer never also holds a staff role, and staff hold at most one duty role. A token
     that breaks these rules is refused (`sod_violation`).
   - **Four-eyes role grants:** `FourEyesRoleGrantPolicy` requires a second, MFA-authenticated `cbdc-admin`, forbids
     self-grants, and refuses any grant that would break segregation of duties.
7. **Step-up (RFC 9470).**
   - **When:** for transfers above `CBDC_IAM_STEP_UP_THRESHOLD_MINOR` (default 100000 fils = 1,000 AED; per wallet tier via `CBDC_IAM_STEP_UP_THRESHOLD_TIER_<n>_MINOR`), and
     for every call made with a staff role.
   - **What:** the token must carry `acr` `loa2` or `loa3` (realm `acr.loa.map`).
   - **Otherwise:** the API returns 401 with
     `WWW-Authenticate: DPoP error="insufficient_user_authentication", acr_values="loa2 loa3"`.
8. **Token validation uses JWT plus JWKS, not introspection, on the hot path.** Spring Security's `NimbusJwtDecoder`
   validates the token against the realm JWKS and checks:
   - the signature, allowing only PS256 and ES256;
   - issuer, audience `cbdc-wallet-api`, `sub`, `exp` and `nbf`;
   - DPoP proof and `cnf.jkt` binding, enforced by the existing FAPI filter.

   Access tokens live 5 minutes, which bounds the revocation gap. Token introspection is reserved for high-risk
   back-office operations and as a later option.
9. **Rollout flag.** IAM is on when `CBDC_IAM_ENABLED=true`. Production must set it; the embedded legacy journey
   suites keep it off. Scope checks (`@PreAuthorize`) stay in place in both modes.
10. **One configuration loader.** Every IAM setting is defined once, with its default and validation, in
    `amanahfi-platform/cbdc-journeys/iam/keycloak/iam-config.sh`: Keycloak image (pinned by digest), URL, port, realm,
    issuer, JWKS, client ids, audience, SSL mode, token and session lifetimes, lockout threshold, step-up threshold and
    ACR values, and allowed algorithms.
    - Required values with no default: the redirect URI, web origin and service JWKS URL, plus the secrets (database
      password, bootstrap admin, API client secret of at least 32 characters). Secrets come only from the environment
      or a vault-injected, gitignored env file (`CBDC_IAM_ENV_FILE`); `--print` masks them.
    - `--check` exits 2 and names every missing or out-of-policy variable (for example lifetimes over 300 s,
      `sslRequired=none`, `loa1` as a step-up level, non-FAPI algorithms, an image without a digest).
    - The realm file holds only `${CBDC_*}` placeholders that Keycloak resolves at import, the compose file uses `:?`
      (no defaults of its own), and Spring binds the same variable names. `CbdcIamProperties.validationErrors` fails
      startup when IAM is on and the issuer or audience is missing.
    - Tests pin the copies together: `CbdcIamConfigLoaderTest` (missing variable fails, secrets masked, Spring and
      `application.yml` defaults equal the loader's) and `CbdcRealmAsCodeContractTest` (every placeholder is defined by
      the loader, no literal client ids or lifetimes).

## Regulated-environment controls (summary)

| Control | Implementation |
|---|---|
| Strong customer authentication / MFA | `acr` LoA map, step-up above threshold, MFA for all staff roles, TOTP HmacSHA256 policy |
| Sender-constrained tokens | DPoP for the public mobile client and the web BFF (`dpop.bound.access.tokens`, `cnf.jkt`, `ath`, `htm`, `htu`, jti replay cache); mTLS certificate-bound tokens for internal services (`tls.client.certificate.bound.access.tokens`) |
| Short-lived tokens, refresh rotation | access 300 s, code 60 s, refresh rotation (`revokeRefreshToken`, reuse 0), SSO idle 15 min / max 4 h |
| Least privilege | `fullScopeAllowed=false`, explicit scope mappings, the app can carry only `wallet-owner` |
| Segregation of duties, four-eyes | domain rules plus tests; admin grants need a second admin |
| Brute force and passwords | lockout after 5 failures (wait up to 15 min), length ≥ 12, history 12, not username or email, self-registration off |
| Audit | user and admin events (with details) on, `jboss-logging` listener emitting JSON to an append-only sink (SIEM/WORM) |
| Key management | realm key providers, PS256 default, rotation by adding a new active key and retiring the old one after the token TTL; HSM-ready through a keystore or vault key provider |
| PII minimisation | no `profile` or `email` scopes in the realm, so access tokens carry `sub`, roles and `acr` only |
| Admin isolation | master realm and admin console reachable only from the admin network or bastion; in production `cbdc` has no admin users |

Mapped generically to PSD2-style SCA, ISO/IEC 27001 Annex A (organisational A.5 and technological A.8 access-control and
logging controls), PCI DSS requirements 7–8 (restrict access by need to know; identify and authenticate users) and
central-bank/BDDK-style access-control expectations. No article numbers are claimed.

## Platform baseline: authN + RBAC for every project

AuthN plus RBAC is mandatory in every project. This ADR's design is the reusable baseline; CBDC is its first adopter.

| Baseline piece | CBDC instance | How another project reuses it |
|---|---|---|
| Realm template | `iam/keycloak/realm-cbdc.json` (placeholders only) | Copy, rename the placeholder prefix, keep the hardening: lifetimes, refresh rotation, lockout, password policy, events, FAPI client policy, `fullScopeAllowed=false`, PS256 |
| Config loader | `iam/keycloak/iam-config.sh` | Same structure: defaults, validation, required secrets, `--check` in CI, `--print` masked |
| Generic role model | `wallet-owner`, `cbdc-operator`, `cbdc-auditor`, `cbdc-admin` | `<resource>-owner` (owns its resource, `sub` is the owner), `<domain>-operator` (runs operations, cannot act as owner), `<domain>-auditor` (read-only), `<domain>-admin` (role grants with four-eyes). Composites map realm roles to fine-grained client roles (`<resource>.read`, `<resource>.write`) |
| Resource-server integration | `KeycloakJwtDecoderFactory` (issuer, audience, `sub`, allowed algorithms), one role mapper (`KeycloakRoleClaimsMapper` in the DPoP filter, `KeycloakRoleConverter` for plain resource servers; both read `realm_access` + `resource_access.<client>`), `CbdcAuthorizationPort` with a pure local PDP, step-up exception and RFC 9470 401 handler | Copy the four classes behind the project's own port; non-Java services use their OIDC library with the same checks and the same role claims |
| Tests | unit (PDP, SoD, converter, validation), functional with signed mock JWTs, Testcontainers Keycloak integration, realm contract test, loader test | Same five suites. Negative cases (wrong issuer, audience, key, algorithm, expiry, missing role, non-owner) are required |
| Local stack | `iam/keycloak/docker-compose.iam.yml` and `iam-up.sh` (about 0.6 GB, started only when needed) | One shared local Keycloak can host one realm per project |

Adoption steps for a project:
1. Copy the realm template and loader, set the client ids and roles, and run `iam-config.sh --check` in CI.
2. Add the resource server with issuer and audience validation and the role converter.
3. Put every access decision behind one authorization port, deny by default.
4. Add the negative-case tests before enabling the flag.

Appendix A (`ADR-019-APPENDIX-A-COPUR-REPO-IAM-STATE.md`) lists the COPUR repositories, their current state and the
adoption effort. It is a read-only heuristic survey: 191 repos, of which 64 have no authN/authZ, 18 are partial, 68
show authN and authZ signals (unverified), and 41 have no runtime code. Because this repository is public, the
appendix names public repositories only and counts private ones.

## Consequences

- Reconciled with PR #160 (merged into this branch at its head `0ef99de9`):
  - **One role source.** Roles come only from #160's `CbdcRoleClaimsMapper` (`KeycloakRoleClaimsMapper`:
    `realm_access.roles` plus `resource_access.<client>.roles`). The loader sets `CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID`
    to `CBDC_IAM_API_CLIENT_ID`, and startup fails if they differ. `KeycloakRoleConverter` stays as the baseline's
    reusable converter for plain (non-DPoP) Spring resource servers.
  - **Ownership.** The wallet's persisted `owner_subject` (#160 V6) is authoritative. The audit-record lookup is
    only a fallback for legacy wallets with no bound owner, and it fails closed on ambiguity.
  - **Two enforcement layers.** #160's `@PreAuthorize` role checks deny first (for example, the outbox returns 403
    `forbidden` to non-operators); the local PDP behind `CbdcAuthorizationPort` then adds ownership, SoD and step-up.
  - **Fail-fast config.** #160's validator no longer requires static SPKI keys when IAM is on, because keys come
    from the realm JWKS.
- The real Keycloak integration tests need Docker. They run in `keycloakIntegrationTest` on the self-hosted Mac runner,
  outside the cumulative `test` task.
- Keycloak has no built-in four-eyes approval for role grants. `FourEyesRoleGrantPolicy` is the tested rule. It must be
  wired into a grant-approval workflow that calls the Keycloak admin API (one service account with `manage-users`, used
  only by that workflow); human admins do not edit roles directly.
- Production needs a clustered Keycloak (2 or more nodes) on HA Postgres, a FAPI-compliant front channel for the
  public app (see open decisions) and SIEM wiring for events.

## Design choices (9 Dec 2026)

| # | Decision | Realm and config implementation in this PR |
|---|---|---|
| 1 | mTLS for internal services; DPoP for public and mobile clients | `cbdc-internal-services` has `tls.client.certificate.bound.access.tokens=true` and `cbdc.fapi2.binding=mtls`, under the new client policy `cbdc-fapi-2-mtls` (`fapi-2-security-profile`). The mobile app and the web BFF have `cbdc.fapi2.binding=dpop`, under `cbdc-fapi-2-dpop` (`fapi-2-dpop-security-profile`). |
| 2 | Step-up by wallet tier, default 1,000 AED | The loader defines `CBDC_IAM_STEP_UP_THRESHOLD_MINOR=100000` plus `CBDC_IAM_STEP_UP_THRESHOLD_TIER_{1,2,3}_MINOR` (each defaults to 1,000 AED; negatives rejected). Spring binds `step-up-threshold-by-tier`, and `CbdcIamProperties.stepUpThresholdFor(tier)` resolves the value. The next step is to pass the source wallet's tier into `CbdcAccessPolicy` (the property and the tests are in place). |
| 3 | Keycloak Operator on Kubernetes in production | Recorded under HA/DR in the architecture doc: 2 or more replicas, HA Postgres, realm import from this realm-as-code through a `KeycloakRealmImport` CR, secrets from the vault. Locally, the compose `iam` profile is unchanged. |
| 4 | A BFF for the web app (strict FAPI 2.0) | New confidential client `cbdc-wallet-web-bff` (`CBDC_IAM_WEB_BFF_CLIENT_ID`): `private_key_jwt` with PS256 and a JWKS URL (`CBDC_WALLET_WEB_BFF_JWKS_URL`), code + PKCE S256 via PAR, DPoP, exact redirect (`CBDC_WALLET_WEB_BFF_REDIRECT_URI`), `fullScopeAllowed=false`. The public `cbdc-wallet-app` stays, for native mobile only. |
| 5 | Auditors keep read-only wallet access, and it is audited | Unchanged PDP rule (an auditor may read and never transfer). Every auditor read is an `allow` decision recorded with actor, resource and reason in the audit stream (Keycloak events plus application audit). |

Implementation tracking: #171. This document records the proposal only and does not enable the identity flow or CBDC.

## Related

- ADR-020 Agent identity and AAA (Proposed): separate platform realm `agents` for machine identities.
