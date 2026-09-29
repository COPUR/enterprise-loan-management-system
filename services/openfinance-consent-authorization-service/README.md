# Consent and Authorization Service

DDD/hexagonal implementation of the consent lifecycle (create, authorize, list, revoke, expire) for UAE Open
Finance. The service is a FAPI 2.0 resource server: it validates DPoP-bound access tokens issued by the Keycloak
FAPI realm, which is the production authorization server. Consent facts are written to a transactional outbox
in the same PostgreSQL transaction as the consent.

- Runtime: Java 21 (Gradle toolchain) + Spring Boot 4
- Architecture: Hexagonal (Ports & Adapters)
- Tests: unit, MockMvc and RestAssured suites with the real security filter chains, Testcontainers PostgreSQL
  suites, and an OpenAPI contract test

## Consent API

Contract: `/api/openapi/consent-authorization-service.yaml`

- `POST /open-finance/v1/consents`
- `GET /open-finance/v1/consents/{consentId}`
- `GET /open-finance/v1/consents` (`?customerId=` optional)
- `POST /open-finance/v1/consents/{consentId}/authorize`
- `PATCH /open-finance/v1/consents/{consentId}/revoke`

### Access tokens (DPoP only)

- Every request needs `Authorization: DPoP <access-token>` and a `DPoP` proof (RFC 9449). The `Bearer` scheme is
  never accepted, and a token without a `cnf.jkt` binding is rejected.
- The token must come from `OPENFINANCE_CA_OAUTH2_ISSUER_URI` (keys from its JWKS), name
  `OPENFINANCE_CA_OAUTH2_AUDIENCE`, be signed with an algorithm from `OPENFINANCE_CA_OAUTH2_JWS_ALGORITHMS`
  (PS256 and ES256 by default) and carry the scope `OPENFINANCE_CA_REQUIRED_SCOPE`.
- The proof must be signed with an algorithm from `OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS` (FAPI 2.0: PS256 and
  ES256 by default); any other algorithm, RS256 included, is `401` with `error="invalid_dpop_proof"` before the
  token or the consent is looked at. Every `WWW-Authenticate: DPoP` challenge advertises that set as `algs`.
- The proof is checked for `htm`, `htu`, `iat`, `jti`, `ath` and the key binding. Behind the TLS-terminating edge,
  `OPENFINANCE_CA_FORWARD_HEADERS_STRATEGY=native` makes `htu` match the public URL.
- Residual risk (ADR-015 exception): the DPoP `jti` replay cache is per pod and no DPoP nonce is issued. The
  gateway's DPoP validation is the compensating control.

A missing or invalid token or proof is `401` with a `WWW-Authenticate: DPoP` challenge; a token without the
required scope is `403`. Both carry the JSON error body (`code` `UNAUTHORIZED` or `FORBIDDEN`, see below). The
challenge names the OAuth error (`invalid_request`, `invalid_token`, `invalid_dpop_proof` or
`insufficient_scope`; none when no credentials were sent) and the accepted proof algorithms (`algs`), and never
carries an `error_description`, so validation detail such as "Jwt expired at ..." is not disclosed.

### Request context

- `X-FAPI-Interaction-ID` is required and must be a UUID. A missing header or a malformed value is
  `400 INVALID_REQUEST`. The response always echoes an interaction id, and error bodies carry it.
- `X-Causation-ID` is kept only when it is a UUID, and `traceparent` only in W3C format; other values are dropped.
- The tenant is configured, never taken from the request: `OPENFINANCE_CA_TENANT_ID`. An `X-Tenant-ID` header is
  optional; if present and different, the request is `403 FORBIDDEN` ("Tenant context mismatch") before any
  state change.

### Ownership rules

The caller comes from the validated token: the participant from `OPENFINANCE_CA_PARTICIPANT_ID_CLAIM` (default
`azp`), the customer from `OPENFINANCE_CA_CUSTOMER_ID_CLAIM` (default `sub`).

- A TPP creates consents only for its own participant id (`403` otherwise) and sees only the consents it holds.
  Anyone else gets `404`, so a consent's existence is not revealed.
- Only the PSU authorizes a consent: through a client in `OPENFINANCE_CA_FIRST_PARTY_CLIENT_IDS` (the bank's
  channel) and with an `acr` listed in `OPENFINANCE_CA_AUTHORIZE_REQUIRED_ACR` (strong customer authentication).
  A TPP token or a PSU token without that `acr` is `403`.
- The list returns only the calling PSU's consents. `?customerId=` is taken from the token when absent; a
  different value is `403`.
- The holding TPP or the PSU can revoke.

### Validation and errors

Error bodies are `{code, message, interactionId, timestamp}` and never contain database or framework detail.

- Inputs are shape-checked and bounded to the database columns before any lookup: consent ids
  (`CONSENT-<UUID>`), customer and participant ids (1-120 characters from `[A-Za-z0-9._:@-]`), purpose and
  revocation reason (at most 500 characters) and scopes (at most 32, each at most 80 characters). A violation is
  `400 INVALID_REQUEST`.
- Unknown paths, wrong methods and unsupported media types keep their status (`404`, `405` with `Allow`, `406`,
  `415`).
- Authorizing an expired or revoked consent is `409 CONFLICT`; a concurrent change to the same consent is
  `409 CONCURRENT_MODIFICATION` (retry the request).

## Embedded authorization-code endpoints (non-production)

`GET /oauth2/authorize` and `POST /oauth2/token` are non-production tooling and are **off by default**
(`OPENFINANCE_CA_EMBEDDED_AS_ENABLED=false`). While off, the controller does not exist and `/oauth2/**` is
denied (`401`) like any other unmapped path. Keycloak provides PAR, `private_key_jwt` and DPoP-bound token
issuance; this server does not.

Enabling it needs an approved ADR-015 exception, and `/oauth2` must stay unrouted at the edge unless that
exception covers it. When enabled:

- Clients must be registered: `openfinance.security.oauth2.clients[n].client-id`, `.participant-id` and
  `.redirect-uris[m]`. Redirect URIs are absolute `https` URIs without a fragment, matched exactly.
- `response_type=code` and `code_challenge_method=S256` only (case-sensitive), for a consent that is authorized,
  active, held by the client's participant and covering the requested scopes.
- Codes live at most 60 seconds: `OPENFINANCE_CA_AUTH_CODE_TTL` defaults to `PT60S`, and a longer value fails
  startup.
- Errors use the RFC 6749 format (`error`, `error_description`). A missing or malformed parameter is
  `invalid_request`; a malformed or mismatched `code_verifier` is `invalid_grant`. The exchange re-checks the
  consent, so a code outstanding when the consent is revoked or expires cannot be redeemed.

The PKCE digest is plain SHA-256 and needs no HSM. The optional SoftHSM PKCS#11 provider
(`OPENFINANCE_CA_SOFTHSM_*`) is disabled in the production profile.

## Internal JWT Lifecycle API

A private API for internal services, served only under `/internal/**` (not publicly routed):

- `POST /internal/v1/authenticate`
- `POST /internal/v1/logout`
- `GET /internal/v1/business`
- `POST /internal/v1/system/secrets`
- `GET /internal/v1/system/secrets/{secretKey}`

Security controls applied:

- Stateless bearer-token security chain for protected internal endpoints; anything else under `/internal/**` is
  denied.
- Signed JWT with issuer/audience validation, `jti`, `iat`, and `exp` checks.
- Token session state with revoke/deactivate semantics (logout and token rotation).
- Brute-force mitigation via failed-login throttling and temporary lockout.
- Standardized JSON error responses for unauthorized/rate-limited access.

Internal OpenAPI contract:

- `/src/main/resources/openapi/internal-jwt-lifecycle-service.yaml`

## Configuration

All runtime configuration comes from environment variables. Values marked **required** have no default. At
startup the service refuses to run when any of them is missing or blank, contains an unresolved `${...}`
placeholder, starts with `RUNTIME_MANAGED`, has leading or trailing whitespace or contains a control character,
and it refuses an H2 datasource outside the `local` and `test` profiles. The check runs before any bean is
created, and the failure names the keys, never their values. A Secret created with `kubectl create secret
--from-file` or from `openssl rand -base64` output keeps the trailing newline, so strip it (for example
`openssl rand -base64 48 | tr -d '\n'`).

Provision these from the service's External Secret: `OPENFINANCE_CA_DATASOURCE_USERNAME`,
`OPENFINANCE_CA_DATASOURCE_PASSWORD`, `OPENFINANCE_INTERNAL_JWT_HMAC_SECRET` (at least 32 bytes),
`OPENFINANCE_INTERNAL_USERNAME` and `OPENFINANCE_INTERNAL_PASSWORD`.

### Identity and resource server

| Variable | Default | Purpose |
|---|---|---|
| `OPENFINANCE_CA_OAUTH2_ISSUER_URI` | **required** | Keycloak FAPI realm issuer; keys are read from its JWKS |
| `OPENFINANCE_CA_OAUTH2_AUDIENCE` | **required** | Accepted audience(s), comma-separated |
| `OPENFINANCE_CA_OAUTH2_JWS_ALGORITHMS` | `PS256,ES256` | Accepted access-token signature algorithms; override only for a controlled issuer migration |
| `OPENFINANCE_CA_DPOP_PROOF_ALGORITHMS` | `PS256,ES256` | Accepted DPoP proof algorithms, advertised as `algs` (RSA or EC only); override only for a controlled client migration |
| `OPENFINANCE_CA_REQUIRED_SCOPE` | **required** | Scope every consent API token must carry |
| `OPENFINANCE_CA_FIRST_PARTY_CLIENT_IDS` | **required** | Client ids of the bank's own channel (PSU tokens) |
| `OPENFINANCE_CA_AUTHORIZE_REQUIRED_ACR` | **required** | `acr` values that count as strong customer authentication |
| `OPENFINANCE_CA_CUSTOMER_ID_CLAIM` | `sub` | Claim holding the PSU's customer id |
| `OPENFINANCE_CA_PARTICIPANT_ID_CLAIM` | `azp` | Claim holding the TPP's participant id |

### Tenancy

| Variable | Default | Purpose |
|---|---|---|
| `OPENFINANCE_CA_TENANT_ID` | **required** | The LFI tenant written to outbox rows and matched against `X-Tenant-ID`; `^[A-Za-z0-9._:-]{1,120}$`, and never the literal `default` |

### Persistence, outbox and expiry

| Variable | Default | Purpose |
|---|---|---|
| `OPENFINANCE_CA_DATASOURCE_URL` | **required** (production) | PostgreSQL JDBC URL; Flyway manages schema `consent_authorization` |
| `OPENFINANCE_CA_DATASOURCE_USERNAME` | **required** (production) | Database user (secret) |
| `OPENFINANCE_CA_DATASOURCE_PASSWORD` | **required** (production) | Database password (secret) |
| `OPENFINANCE_CA_PERSISTENCE_MODE` | `database` | `database` (JPA) or `inmemory` (local runs and tests only) |
| `OPENFINANCE_CA_OUTBOX_ENABLED` | `true` | Transactional outbox for consent facts; `false` only with `inmemory` |
| `OPENFINANCE_CA_EXPIRY_SWEEP_ENABLED` | `true` | Scheduled sweep that persists `EXPIRED` and its `ConsentExpired` fact (every pod sweeps; claims skip rows another pod holds) |
| `OPENFINANCE_CA_EXPIRY_SWEEP_INTERVAL` | `PT1M` | Delay between sweep runs |
| `OPENFINANCE_CA_EXPIRY_SWEEP_MAX_PER_RUN` | `500` | Upper bound of expiries per run |

### Runtime

| Variable | Default | Purpose |
|---|---|---|
| `OPENFINANCE_CA_SERVICE_NAME` | `openfinance-consent-authorization-service` | Application name and metrics `service` tag |
| `OPENFINANCE_CA_MANAGEMENT_PORT` | `8081` | Actuator port in the production profile |
| `OPENFINANCE_CA_FORWARD_HEADERS_STRATEGY` | `native` | Honour forwarded scheme and host from the trusted edge (production profile) |

### Embedded authorization server (non-production)

| Variable | Default | Purpose |
|---|---|---|
| `OPENFINANCE_CA_EMBEDDED_AS_ENABLED` | `false` | Enables `/oauth2/authorize` and `/oauth2/token` (ADR-015 exception only) |
| `OPENFINANCE_CA_AUTH_CODE_TTL` | `PT60S` | Authorization-code lifetime; must be positive and at most `PT60S` |
| `OPENFINANCE_CA_ACCESS_TOKEN_TTL` | `PT15M` | Lifetime reported for embedded tokens |
| `OPENFINANCE_CA_REFRESH_TOKEN_TTL` | `PT12H` | Refresh-token lifetime of the embedded server |
| `OPENFINANCE_CA_SOFTHSM_ENABLED` | `true` | SoftHSM PKCS#11 SHA-256 provider (the production profile forces `false`) |
| `OPENFINANCE_CA_SOFTHSM_FALLBACK_TO_JDK` | `true` | Fall back to the JDK digest when SoftHSM is unavailable |
| `OPENFINANCE_CA_SOFTHSM_LIBRARY_PATH` | `/opt/softhsm2-devel/lib/softhsm/libsofthsm2.so` | SoftHSM library |
| `OPENFINANCE_CA_SOFTHSM_TOKEN_LABEL` | `first token` | SoftHSM token label |
| `OPENFINANCE_CA_SOFTHSM_SLOT_LIST_INDEX` | `0` | SoftHSM slot index |

### Internal API

| Variable | Default | Purpose |
|---|---|---|
| `OPENFINANCE_INTERNAL_JWT_HMAC_SECRET` | **required** | HMAC key for internal JWTs, at least 32 bytes (secret) |
| `OPENFINANCE_INTERNAL_USERNAME` | **required** | Internal client username (secret) |
| `OPENFINANCE_INTERNAL_PASSWORD` | **required** | Internal client password (secret) |
| `OPENFINANCE_INTERNAL_ISSUER` | `openfinance-internal-auth` | Issuer of internal JWTs |
| `OPENFINANCE_INTERNAL_AUDIENCE` | `openfinance-internal-clients` | Audience of internal JWTs |
| `OPENFINANCE_INTERNAL_ACCESS_TOKEN_TTL` | `PT15M` | Internal token lifetime |
| `OPENFINANCE_INTERNAL_ALLOWED_CLOCK_SKEW` | `PT30S` | Clock skew tolerated when validating internal tokens |
| `OPENFINANCE_INTERNAL_MAX_FAILED_ATTEMPTS` | `5` | Failed logins before lockout |
| `OPENFINANCE_INTERNAL_FAILED_ATTEMPT_WINDOW` | `PT15M` | Window in which failed logins are counted |
| `OPENFINANCE_INTERNAL_LOCK_DURATION` | `PT15M` | Lockout duration |
| `OPENFINANCE_INTERNAL_TOKENS_STORAGE` | `database` | `database` or `memory` (local runs and tests only) |
| `OPENFINANCE_INTERNAL_SECRETS_STORAGE` | `database` | `database` or `memory` (local runs and tests only) |

## Profiles

- `production`: PostgreSQL with Flyway (`ddl-auto: validate`), the outbox on, SoftHSM off, graceful shutdown and
  actuator on the management port. This is the profile the Helm values activate.
- `local`: developer runs only. It permits the embedded H2 database that `bootRun` puts on the classpath; there
  is no committed `application-local.yml`, so every value is passed as an environment variable or argument (see
  below). H2 is not packaged in the boot jar.
- `test`: automated tests only (`src/test/resources/application-test.yml`, random secrets per JVM).

## Probes and metrics

- The kubelet probes `GET /livez` and `GET /readyz` on the server port; in production, readiness includes the
  database.
- In production, actuator runs only on the management port (`OPENFINANCE_CA_MANAGEMENT_PORT`) and exposes only
  `health` and `prometheus` (`/actuator/prometheus` for the ServiceMonitor). `/actuator/**` on the server port is
  `401`. Health details are never shown.
- Outside the production profile, actuator shares the server port.

## Running locally

With the in-memory adapters and a local Keycloak realm (any realm that issues DPoP-bound tokens with the
configured audience, scope and `acr`):

```bash
export OPENFINANCE_CA_OAUTH2_ISSUER_URI=http://localhost:8080/realms/<fapi-realm>
export OPENFINANCE_CA_OAUTH2_AUDIENCE=consent-api
export OPENFINANCE_CA_REQUIRED_SCOPE=consents
export OPENFINANCE_CA_FIRST_PARTY_CLIENT_IDS=consent-portal
export OPENFINANCE_CA_AUTHORIZE_REQUIRED_ACR=<acr of the realm's SCA flow>
export OPENFINANCE_CA_TENANT_ID=LOCAL-LFI
export OPENFINANCE_CA_PERSISTENCE_MODE=inmemory
export OPENFINANCE_CA_OUTBOX_ENABLED=false
export OPENFINANCE_CA_SOFTHSM_ENABLED=false
export OPENFINANCE_INTERNAL_TOKENS_STORAGE=memory
export OPENFINANCE_INTERNAL_SECRETS_STORAGE=memory
export OPENFINANCE_INTERNAL_USERNAME=local-internal-client
export OPENFINANCE_INTERNAL_JWT_HMAC_SECRET="$(openssl rand -base64 48)"
export OPENFINANCE_INTERNAL_PASSWORD="$(openssl rand -base64 24)"

./gradlew -p services/openfinance-consent-authorization-service bootRun \
  --args='--spring.profiles.active=local --server.port=8085 --spring.jpa.hibernate.ddl-auto=none'
```

`GET http://localhost:8085/livez` then answers `200`. The issuer is contacted on the first API call, not at
startup. To run against PostgreSQL instead, start `postgres` from the repository's `docker-compose.yml`, use
`--spring.profiles.active=production` and set `OPENFINANCE_CA_DATASOURCE_*` in place of the in-memory settings.

## Tests

```bash
./gradlew -p services/openfinance-consent-authorization-service test
./gradlew -p services/openfinance-consent-authorization-service integrationTest
./gradlew -p services/openfinance-consent-authorization-service check
```

- `test` runs the unit, MockMvc and RestAssured suites. They use the real security filter chains and Spring
  Boot's issuer-uri decoder against an in-JVM issuer; no Docker is needed.
- `integrationTest` runs the Testcontainers PostgreSQL suites (tag `postgres`): consent and outbox atomicity,
  locking, the expiry sweep and the full API lifecycle over HTTP. **It needs Docker**, and without Docker it
  fails instead of skipping.
- `check` runs both, then `jacocoTestCoverageVerification` on the merged execution data: at least 85% line and
  85% branch coverage. The coverage gate depends on `integrationTest`, so it cannot pass without the PostgreSQL
  evidence. CI agents running `check` need a Docker daemon (the GitLab quality gate uses a `docker:dind` service).
- `test --tests '*ConsentAuthorizationOpenApiContractTest'` compares the implemented operations, headers and
  parameters with the canonical OpenAPI contract.

## Known gaps

Traceability items that this service does not close yet. Each has a target and an owner outside this change.

- **Bearer in other OpenAPI contracts.** This contract declares `dpopAuth` as HTTP scheme `DPoP`, which is what
  the service enforces (guardrails catalog section 2.B: DPoP token type for protected resource endpoints), and
  `ConsentAuthorizationOpenApiContractTest` fails if it drifts. Ten other contracts under `api/openapi/` still
  declare `dpopAuth` with `scheme: bearer`, each next to a separate `bearerAuth` scheme. The target is
  `scheme: DPoP` in each, versioned under ADR-007 section Guardrails wherever the change breaks that service's
  clients. The owners are those services' teams.
- **Error responses still missing from the contract.** The contract lists 401 and 403 with `ErrorResponse` for
  every operation, but not the 409 responses of authorize and revoke (`CONFLICT`, `CONCURRENT_MODIFICATION`),
  the 400 responses of the operations other than create, or the 404 body. The OpenAPI owner adds them as backward
  compatible additions.
- **Authorization and revocation actors are not recorded.** A PSU revoke through the bank's channel and a TPP
  revoke produce the same consent row and the same `ConsentRevoked` fact, and an authorization records no actor.
  Outbox HLD section 17 (actor/workload identity), CMS HLD section 5 (`audit_trail.actor_id`) and TC-AUD-002/003
  require that evidence. Backlog story: write an audit-trail record in the same transaction as the consent
  change. It carries the actor type (PSU or TPP), the client id and a pseudonymous actor reference, never a raw
  customer id. Add a Testcontainers test that tells a PSU revoke from a TPP revoke.

## Credential Handling and Data-at-Rest

- Do not store real credentials in local `.env` files or source.
- Provision runtime credentials through `POST /internal/v1/system/secrets`.
- Persistence stores masked value and salted hash metadata only.
- Apply database encryption-at-rest and restricted access for credential tables.

Reference policy:

- `/docs/architecture/DATA_AT_REST_POLICY.md`
