# ADR-020: Agent identity and AAA (authentication, authorisation, audit)

- Status: **Proposed** (defaults pending approval by the repository owner)
- Date: 9 Dec 2026
- Relates to: ADR-019 (CBDC Keycloak IAM, Accepted)

## Context

The delivery agents (chief agents per product line, their sub-agents, the BDAT architects, the Temporal workers
that run one queue per repository, CI jobs and the release dashboard) all act today through one shared GitHub
account. Only one chief has its own fine-grained token. Actions cannot be attributed to an agent, privileges are
not scoped per repository or queue, and there is no tamper-evident record of credential use.

## Decision

1. **Separate platform realm `agents`** (not a section of the CBDC realm). Machine identities never share a realm
   with customer or staff identities, so realm-level policies (token lifetimes, events, brute force) can be strict
   for machines without touching customer flows. The realm file `amanahfi-platform/cbdc-journeys/iam/keycloak/agents/realm-agents.json` is
   **generated** by the orchestrator (`python -m orchestrator.aaa realm --placeholders`) from its repository list,
   so a new repository gets its identities automatically. It is not imported by the CBDC compose stack. Because
   this repository is public, the committed file is the public-safe template (`--public-safe`): identities tied to
   private repositories are generated locally at bootstrap and never committed here.
2. **One confidential service-account client per agent**: `agent-<chief>`, `agent-<chief>-dev`,
   `agent-<chief>-reviewer`, `agent-bdat-<architect>`, `worker-<chief>`, `ci-<chief>`, `release-dashboard-svc`
   (40 clients for 7 product lines locally; the public template lists the 30 that name only public repositories).
3. **Authentication**: `private_key_jwt` (PS256) only. Private keys live only in the macOS keychain of the host
   running the agent; Keycloak reads each public JWKS from `${CBDC_AGENTS_JWKS_BASE_URL}/<client>.jwks.json`.
   No client secrets exist. Access tokens 300 s maximum (validated by the loader), no refresh tokens.
4. **Authorisation**: least-privilege realm roles `<kind>:<target>:<action>`, for example
   `repo:ev_pnc_consent_decision:write`, `queue:chief-con:consume`, `release:con:plan`,
   `credential:chief.con.github-pat:read`. Wildcard targets are allowed only for `read` and `review`
   (BDAT architects). Release approval stays a human role on the release dashboard.
5. **Delegation (RFC 8693)**: standard token exchange is enabled only on `agent-<chief>` clients. A delegated
   token is accepted only if `sub` is the delegating human, `azp` is the agent, `act.sub` (when present) is the
   agent, the issuer matches and the lifespan is at most 300 s. Keycloak 26 does not emit `act` natively; until a
   protocol mapper adds it, `azp` is the actor.
6. **Audit**: an append-only, hash-chained table in a dedicated database `iam_audit` with its own NOLOGIN owner,
   an INSERT/SELECT-only writer role and a SELECT-only reader role. Triggers block UPDATE, DELETE and TRUNCATE
   (also for the superuser) and reject rows that do not extend the chain. Credentials appear only as SHA-256
   fingerprints of their id or token id, never as values. Retention 400 days through a purge function that moves
   the chain anchor. Sources: Keycloak user and admin events, keychain reads, Temporal activities, GitHub calls,
   dashboard RBAC decisions.
7. **Enforcement rollout**: the Temporal interceptor starts in audit mode (denials are recorded as "not enforced")
   and is switched to enforce once callers present Keycloak-issued agent tokens that the interceptor verifies.

## Loader (single configuration source)

`iam/keycloak/iam-config.sh`: `CBDC_AGENTS_REALM_ENABLED` (false), `CBDC_AGENTS_REALM` (agents),
`CBDC_AGENTS_ACCESS_TOKEN_LIFESPAN` (300, range 60..300), `CBDC_AGENTS_EVENTS_EXPIRATION` (34560000 s),
`CBDC_AGENTS_JWKS_BASE_URL` (no default; required when enabled; exact URL, no wildcard, no trailing slash).

## GitHub side

- Now: one fine-grained token per chief, limited to that chief's single repository, stored only in the keychain
  under `chief.<chief>.github-pat`. Permissions: Contents read/write, Pull requests read/write, Issues read/write,
  Actions read, Checks read, Commit statuses read, Metadata read. Not granted: Administration, Secrets, Variables,
  Environments, Webhooks, Workflows, Members.
- Target: one GitHub App per chief with the same permissions, installed on that repository only (1-hour tokens).

## Consequences

- Every agent action is attributable and least-privilege; leaked agent keys are scoped to one repository or queue.
- Key generation and JWKS publication add an operational step per agent (pending).
- Pending: live import of the realm with a Keycloak integration test, JWKS hosting, key generation script,
  verification of agent tokens in the Temporal interceptor, and the `act` claim mapper.

## Tests

`CbdcAgentsRealmContractTest` (14 cases): placeholders defined by the loader, confidential `client-jwt` service
accounts only, no secrets or refresh tokens, token exchange only on chief agents, least-privilege roles, events
without representations, public template names only public chiefs, not imported by the CBDC stack, and loader validation.
