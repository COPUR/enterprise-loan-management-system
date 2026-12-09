# CBDC Wallet IAM Architecture (Keycloak, regulated environment)

Decision record: [ADR-019](decisions/ADR-019-cbdc-keycloak-iam-regulated.md) (Proposed). Code: `amanahfi-platform/cbdc-journeys`.

## 1. Components

```mermaid
flowchart LR
  subgraph Channels
    APP["cbdc-wallet-app (mobile)<br/>public client<br/>code + PKCE S256 + PAR + DPoP"]
    BFF["cbdc-wallet-web-bff<br/>confidential BFF<br/>private_key_jwt + PAR + DPoP"]
    SVC["internal services<br/>cbdc-internal-services<br/>private_key_jwt + mTLS-bound tokens"]
    DASH["release dashboard<br/>release-dashboard<br/>PKCE S256 + PAR; viewer / release-manager"]
    OPS["staff console<br/>operator / auditor / admin<br/>MFA (loa2+)"]
  end
  subgraph IdP["Keycloak 26.8 cluster (realm cbdc)"]
    KC["OIDC / PAR / token endpoint<br/>client policy fapi-2-dpop"]
    AZ["Authorization Services<br/>resources: wallet, outbox<br/>scopes: wallet:read, wallet:transfer, outbox:read"]
    EV["user + admin events"]
    KEYS["realm keys PS256<br/>(HSM / vault provider ready)"]
  end
  PG[("Postgres HA<br/>Keycloak DB")]
  SIEM[("append-only audit sink<br/>SIEM / WORM")]
  subgraph API["cbdc-journeys (resource server)"]
    F["FAPI filter<br/>DPoP proof + cnf.jkt"]
    D["Spring Security NimbusJwtDecoder<br/>JWKS, iss, aud, sub, exp, PS256/ES256"]
    RC["KeycloakRoleConverter<br/>realm_access / resource_access"]
    G["CbdcIamGuard"]
    P["CbdcAuthorizationPort<br/>CbdcAccessPolicy (local PDP)<br/>owner, RBAC, SoD, step-up"]
    O["CbdcWalletOwnershipPort<br/>single owner = sub"]
    L[("CBDC ledger DB")]
  end
  APP -->|PAR + auth code| KC
  BFF -->|PAR + auth code, private_key_jwt| KC
  SVC -->|client credentials| KC
  DASH -->|PAR + auth code (PKCE)| KC
  OPS -->|auth code + OTP/WebAuthn| KC
  KC --- PG
  KC --> EV --> SIEM
  KC --- KEYS
  APP -->|DPoP token| F
  SVC -->|DPoP token| F
  OPS -->|DPoP token| F
  F --> D -->|JWKS fetch + cache| KC
  D --> RC --> G --> P --> O --> L
  P -. optional UMA / permission ticket .-> AZ
```

## 2. High-value transfer with step-up

```mermaid
sequenceDiagram
  participant U as Wallet owner (app)
  participant K as Keycloak (realm cbdc)
  participant A as cbdc-journeys
  U->>A: POST /digital-dirham/transfer (DPoP token, acr=loa1, 1,500 AED)
  A->>A: verify DPoP + JWT (JWKS, iss, aud) and roles
  A->>A: CbdcAccessPolicy: owner ok, amount > threshold, acr not in {loa2, loa3}
  A-->>U: 401 WWW-Authenticate: DPoP error="insufficient_user_authentication", acr_values="loa2 loa3"
  U->>K: PAR + authorize (acr_values=loa2, PKCE S256) then OTP/WebAuthn
  K-->>U: new DPoP-bound token (acr=loa2, 300 s)
  U->>A: retry transfer with the same Idempotency-Key
  A->>A: policy allows, then ledger checks (freeze, limits, mandate)
  A-->>U: 201 Created
```

## 3. Realm design

| Item | Setting |
|---|---|
| Realm | `cbdc`, `sslRequired=external` locally (`all` in production via env override), self-registration off, login by username only |
| Clients | `cbdc-wallet-api` (confidential, Authorization Services, no user flows), `cbdc-wallet-app` (native mobile only: public, PKCE S256, PAR required, DPoP), `cbdc-wallet-web-bff` (web BFF: confidential, `private_key_jwt`, PKCE S256, PAR, DPoP), `cbdc-internal-services` (service account, `client-jwt`, mTLS certificate-bound tokens, policy `cbdc-fapi-2-mtls`), `release-dashboard` (local orchestrator dashboard: public, PKCE S256, PAR, exact redirect; client roles `viewer` and `release-manager`, where `release-manager` includes `viewer`; groups `release-viewers` and `release-managers`; no wallet access) |
| Client scopes | `basic` (sub, auth_time), `roles` (realm + client roles), `acr`, `cbdc-wallet-api-audience`, API scopes `cbdc:wallet.read`, `cbdc:wallet.transfer` (optional, consented), `cbdc:journey.read`. No `profile` or `email` scopes |
| Realm roles (duties) | `wallet-owner` → client roles `wallet.read` + `wallet.transfer`; `cbdc-operator` → `outbox.read` + `wallet.read`; `cbdc-auditor` → `audit.read` + `wallet.read`; `cbdc-admin` → none |
| Groups | `/customers`, `/cbdc-operations`, `/cbdc-audit`, `/cbdc-iam-admins` (roles are granted through groups only) |
| Least privilege | `fullScopeAllowed=false`; the app may only carry `wallet-owner` and its client roles, so staff cannot use the customer app with staff powers |
| Authorization Services | `ENFORCING`, `UNANIMOUS`. Resource `wallet` is typed (`urn:cbdc-wallet-api:resources:wallet`), with one instance per wallet owned by its subject when registered through the Protection API. Resource `outbox` is a single resource. Policies: `only-wallet-owner-role`, `only-cbdc-operator`, `require-mfa-loa2` (regex on `acr`). Permissions: `wallet-read-permission`, `wallet-transfer-permission`, `outbox-read-permission` |
| LoA | `acr.loa.map = {loa1:1, loa2:2, loa3:3}`. Authentication flows set LoA 2 for OTP/WebAuthn and LoA 3 for a hardware key or passkey |
| Tokens | access 300 s, code 60 s, refresh rotation with no reuse, SSO idle 900 s / max 14,400 s, `defaultSignatureAlgorithm=PS256` |
| Audit | user events (login, token, PAR, credential and permission events, lockouts) and admin events with representation details. The JSON log listener feeds an append-only sink. The DB holds 90 days; the SIEM keeps the long-term copy |
| Secrets | `${CBDC_WALLET_API_CLIENT_SECRET}`, redirect URIs and JWKS URL are env placeholders filled from the vault. Realm exports are gitignored |

## 4. Authorization model (local PDP)

| Permission | Allowed | Denied (code) |
|---|---|---|
| `wallet:read` | the owner (`wallet-owner`, `sub` = owner); `cbdc-operator` or `cbdc-auditor` with MFA | non-owner or unknown wallet (`wallet_access_denied`, the same answer so ids cannot be enumerated); no role (`missing_role`); admin (`missing_role`) |
| `wallet:transfer` | the owner. Above the threshold, `acr` must be loa2 or loa3 | any staff role (`sod_staff_cannot_move_funds`); non-owner (`wallet_access_denied`); amount ≤ 0 (`invalid_amount`); step-up needed (401 `insufficient_user_authentication`) |
| `outbox:read` | `cbdc-operator` with MFA | everyone else (`outbox_requires_operator`) |
| any | — | conflicting roles (`sod_violation`); staff without MFA (401 step-up) |

Where the PDP runs:
- **Locally, in-process.** The token signature has already been verified against the JWKS. Ownership is a ledger fact,
  the payment path makes no extra IdP call, and every rule has unit tests.
- **Keycloak Authorization Services** holds the same model. Use it when a central decision is needed: UMA permission
  tickets for delegated or third-party access, or a policy admin UI for the IAM team.

## 5. Local development vs production

| | Local / CI | Production |
|---|---|---|
| Keycloak | `bash iam/keycloak/iam-up.sh up` (separate compose project `cbdc-iam`, start-dev, Keycloak about 0.53 GB of a 1 GB cap plus Postgres about 0.05–0.1 GB of 256 MB, one node), or Testcontainers in `keycloakIntegrationTest` | **Keycloak Operator on Kubernetes (approved 9 Dec 2026)**: `Keycloak` CR with 2 or more replicas behind TLS, a `KeycloakRealmImport` CR fed from this realm-as-code, secrets from the vault, health and metrics on the management port |
| Database | `keycloak-db` Postgres 17 container (256 MB) | HA Postgres (primary plus synchronous replica), PITR backups, encrypted at rest |
| TLS | HTTP on loopback only | TLS 1.2+/1.3 everywhere, `sslRequired=all`, mTLS client certificates and certificate-bound tokens for internal services (approved) |
| Secrets | random values in an untracked env file named by `CBDC_IAM_ENV_FILE` | Vault / KMS injected at start; client secrets and keys rotated |
| Keys | generated by Keycloak | HSM or vault-backed key provider, scheduled rotation (overlap ≥ token TTL) |
| Admin | bootstrap admin from env, local only | master realm on the admin network only; break-glass account sealed; four-eyes on role grants |
| DR | none | cross-region standby DB plus realm-as-code re-import; RPO ≤ 5 min, RTO ≤ 30 min (target) |

## 6. Operations

- **Configuration:** every setting lives in `iam/keycloak/iam-config.sh` (the single loader). Run
  `bash iam/keycloak/iam-config.sh --print-defaults` to see the defaults and `--check` to validate an environment.
  The loader names every required variable that has no default: `CBDC_WALLET_APP_REDIRECT_URI`,
  `CBDC_WALLET_APP_WEB_ORIGIN`, `CBDC_INTERNAL_SERVICES_JWKS_URL`, `CBDC_IAM_DB_PASSWORD`,
  `CBDC_IAM_BOOTSTRAP_ADMIN_USER`, `CBDC_IAM_BOOTSTRAP_ADMIN_PASSWORD`, `CBDC_WALLET_API_CLIENT_SECRET`.
- **Start locally:** put those values, filled from the keychain or vault, in a gitignored env file such as
  `iam/keycloak/.env.iam`, then run `CBDC_IAM_ENV_FILE=iam/keycloak/.env.iam bash iam/keycloak/iam-up.sh up`.
  On a shared workstation, check host load and memory first.
- **Stop:** `iam-up.sh down` keeps the data volume; `iam-up.sh purge` also removes it.
- **Enable in the service:** source the loader (it exports the variables), then set `CBDC_IAM_ENABLED=true`. Spring
  reads `CBDC_JOURNEYS_JWT_ISSUER`, `CBDC_JOURNEYS_JWT_AUDIENCE`, `CBDC_IAM_ISSUER_URI`, `CBDC_IAM_JWK_SET_URI`,
  `CBDC_IAM_API_CLIENT_ID`, `CBDC_IAM_STEP_UP_THRESHOLD_MINOR`, `CBDC_IAM_STEP_UP_ACR_VALUES` and
  `CBDC_IAM_ALLOWED_ALGORITHMS`, and refuses to start when IAM is on and the issuer or audience is missing.
