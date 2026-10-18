# Regression parity suite

Compares the monolith (the oracle) with the extracted `fintechbankx-*` services, black-box over HTTP.
The same scenario runs against both. Responses are normalized and compared. Every difference has to be an
accepted, intentional change listed in `catalog/intentional-differences.yaml`, or the run fails
(ADR-029, adr-runbooks PR #10).

## Layout

| Path | What it is |
|---|---|
| `parity-harness/` | The runner: plain Java, no Spring, built test-first. CLI `com.bank.parity.cli.ParityCli`. |
| `monolith-oracle/` | Boots the monolith's loan, customer, payment, risk and compliance code (Spring Boot 3.3). |
| `open-finance-oracle/` | Boots the monolith's open finance capabilities (atm data, product catalog, banking metadata, account information, corporate treasury, payee verification, consent, request to pay, recurring payments, bulk payments) on their in-memory adapters (Spring Boot 4.0.7 / Spring Framework 7, like `open-finance-infrastructure`). |
| `catalog/scenarios/*.yaml` | Scenarios, one file per context. Each one is keyed to a row of `docs/alignment/monolith-to-repo-alignment.csv` in the enterprise-architecture repo. |
| `catalog/routes/monolith.yaml`, `catalog/routes/services.yaml` | How each neutral operation (`loan.create`, ...) is called on each side: service id, method, path, field renames, defaults such as `currency`, and `replace` (a dotted field path such as `Data.ConsentId` whose value one side swaps for its own fixture when the step sends it, e.g. the monolith's seeded bulk consent). |
| `catalog/actors.yaml` | Callers (banker, customer, service clients, open finance TPPs...) with realm roles, `sub`, `azp`, and for TPPs `dpop: true` and `scopes`. |
| `catalog/intentional-differences.yaml` | Accepted behaviour changes (ADR-029 section 2.4), each with an owner, the decision that allows it, its approval state and the exact scenarios, steps, statuses, paths and service values it covers. |
| `catalog/ignore.yaml` | Volatile fields that are never compared (timestamps, links), fields compared for presence only (`mask`) and arrays compared as sets (`unordered`, e.g. consent `scopes`). |
| `catalog/events.yaml` | The domain events compared beside the HTTP rows: which contexts, and per neutral event the monolith class and basis, the service's public type, the key and the fields on each side. |
| `catalog/stores.yaml` | The outbox table per service id and the monolith tables the migrated projections read; the harness refuses a database role that can write any of them. |
| `catalog/state.yaml` | The read played on each side after a money-moving command, to compare stored state with that side's own answer. |
| `catalog/migrated/*.sql`, `catalog/migrated/seed/monolith-data.sql` | Projections of the legacy rows into the services' read shapes for rows LP-02 and CR-02 (contract: `key text, body jsonb`, one `?` = the run currency), and the deterministic legacy data of the local lane. |

## How a comparison works

1. Each step renders its body and path from the scenario variables of that side. Generated ids are captured
   per side (`capture: {loanId: $.loanId}`), so the monolith's `LOAN-1` and the service's `LOAN-9` are
   both compared as `${loanId}`.
   `capture: {etag: "header:ETag"}` reads a response header instead. Steps may add request `headers`
   (overriding route headers; an empty value drops the header, for missing-header cases) and ordered
   `query` parameters, and list response headers to compare (`compareHeaders: [X-OF-Entitlement]`, reported
   as `$headers.<Name>`). `pauseMs: 3000` waits that long before the step, once for both sides, for a service
   that moves a resource forward on a schedule (bulk files).
   `sameAs: <earlier step id>` holds the service to one answer: its status and normalised body must equal that
   earlier step's, whatever `compare` says (ADR-025 item 5: an unknown id and another TPP's id get one fixed
   answer per resource type, and a body-referenced consent one fixed 403). A different answer is a NOT_UNIFORM
   regression that no rule can accept; the oracles' self-parity runs skip it.
2. Bodies are normalized: ignored paths dropped, `unordered` arrays sorted, numbers compared exactly, scale included
   (`100.00` differs from `100`, so money keeps its currency scale).
3. Differences are `STATUS`, `VALUE`, `TYPE`, `MISSING_IN_SERVICE`, `ADDED_IN_SERVICE` or `NOT_UNIFORM`. Each is looked up
   in the intentional-differences registry.
4. Verdict per scenario, best to worst: `MATCH`, `INTENTIONAL`, `NOT_RUNNABLE` (no route, or no URL for that
   service yet), `ADDITIVE` (unaccepted new field), `REGRESSION`, `ORACLE_MISMATCH` (the monolith did not do
   what the catalog says), `ERROR` (unreachable).
5. Gate: fails on `ADDITIVE`, `REGRESSION`, `ORACLE_MISMATCH`, `ERROR` and `NOT_RUNNABLE` (ADR-029 section
   2.5: a scenario that did not run never passes), and when no scenario was selected. `--require-all` is the
   default and still accepted. `--allow-not-runnable` (local debugging only; refused with `--require-all` and
   `--cutover`) turns a verdict whose only failures are `NOT_RUNNABLE` into `INCOMPLETE`, exit 0; never `PASSED`.
   Every run prints the number of `NOT_RUNNABLE` scenarios beside the totals, and while any remain its numbers may
   not be used as a matrix parity label (governance ruling 2026-10-08). A token endpoint
   that refuses or cannot be reached makes the scenario `ERROR` (the report is still written); an actor the
   realm cannot represent stays `NOT_RUNNABLE`. With `--cutover` (not combinable with `--allow-not-runnable`), also on every
   accepted difference whose rule is not `approved`, one gate line per rule naming the scenarios that used it.
   A cut-over run takes whole contexts only (no `--scenario` or `--row`) and needs `--revision` for the
   monolith and every service it calls; the report writes them as `revisions` and states its `scope`.
   Every report lists the rules it relied on with their owner, decision and approval state.

## Accepted differences

A rule in `intentional-differences.yaml` is proposed by the owning squad and approved by the Architecture
Board (project default, 2026-10-08). The loader refuses a rule that has no `owner`, `decision`, `approval` or
exact `scenarios`, that accepts a STATUS difference without both exact codes, that accepts 401, 403 or 429
without an authorization tag, or that has a key it does not know (so a typo cannot widen a rule). Error
mappings are listed step by step (`INT-ERROR-400`, `-404`, `-409`, `-422`), and where the service's answer is
fixed the rule pins it (`serviceValues`, or `stepValues` per step; instead of an exact value a rule may
name a shape, `shape:currency`, `shape:iso-date`, `shape:iso-instant` or `shape:uuid`; free `re:` patterns are refused; on a rule that accepts a status change the pins also hold on the service's body, `$` or `$.field`, so `200 -> 422` can be accepted only with the ruled error code), and the loader refuses VALUE, TYPE and ADDED_IN_SERVICE rules
unless every listed path is pinned, so for example RK-12 must answer REVIEW / UNSUPPORTED_CURRENCY and the
loan schedule total of each step must be that loan's amortised amount. A `serviceValues` pin reads the service's
side only; where the accepted change is an amount re-answered at the currency's minor unit the rule carries
`amountAtScale: <0..4>` instead (or as well), which holds both sides: the difference passes only when the
monolith's and the service's values are plain decimals (JSON strings or numbers), numerically equal, and the
service's has exactly that many decimal places (`"25" -> "25.00"` at 2; `"26" -> "25.00"`, `"250" -> "25.00"`,
`"25" -> "25.01"` and `"25" -> "25.0"` stay regressions). The loader allows `amountAtScale` on rules whose
`kinds` are `VALUE` only. Where the accepted monolith figure is a fixed value rather than an equal figure at
another scale, the rule pins the monolith side too, `monolithValues` (path -> values) rule-wide or
`monolithStepValues` ("SCENARIO/stepId" -> path -> values) per step, with the same exact-or-shape semantics
as the service pins: where a pin covers the path the monolith's value must be one listed, and with
`monolithStepValues` only the listed steps are accepted, each at the paths its own entry (or `monolithValues`)
pins. The loader allows them on paired kinds only (`VALUE`, `TYPE`, `MISSING_IN_SERVICE`), at the rule's own
`paths` and `steps`, with at least one exact value or named shape per pin (no free `re:` patterns). So
`INT-BULK-REPORT-AMOUNT-MINOR-UNITS` accepts `"1500.00" -> "1500"` on LP-09-D10's report-jpy and
`"1.23" -> "1.234"` on report-kwd, and `"1499.00" -> "1500"`, `"15000.00" -> "1500"`, `"1.24" -> "1.234"` or
one step's pair on the other step stay regressions; `INT-OF-BFD-ENTITLEMENT-FROM-SCOPES` accepts the monolith's
masked `"****"` and `RESTRICTED` only. An `amountAtScale` rule must list its `steps`, and reads no sign or
trailing text (`"+25"`, `"25abc"`; a leading minus is a figure). An `approved` rule needs `approvedBy`
and `approvedOn` (a real date, YYYY-MM-DD). `approval.state` is `proposed`, `pending_decision` (waiting
on the user) or `approved`; only approved rules count for cut-over: a `--cutover` run fails on any other.
A rule that accepts an interim difference (waiting on a service fix or a pending decision) carries `expires`
(YYYY-MM-DD; required on `pending_decision` rules); past that date the loader refuses the registry until the
rule is renewed or removed. Permanent intended changes have no expiry.
A green run without `--cutover` shows behaviour is explained, not that the explanation was approved.

## Where a parity run sits in a cut-over

Per service, in this order (ADR-026 backfill, ADR-029 parity):

1. Behaviour parity on fresh data, before the backfill: the scenarios in this catalog, against the monolith
   oracle and the composed services, gate green with `--cutover`.
2. Backfill, then reconcile (the service repo's backfill and verify tooling).
3. Read parity on migrated records (rows LP-02 and CR-02, a required gate, project default 2026-10-08): for a
   sample of migrated ids, the loan, customer and credit position on the service are compared with **the legacy
   rows at the backfill snapshot**, read over JDBC (`--monolith-db`, read-only, one REPEATABLE READ snapshot per
   scenario) through the reviewed projections in `catalog/migrated/*.sql`, money compared exactly (`flatTotalRate`,
   `monthlyPayment`, outstanding amounts, scale included). The monolith side of these rows is therefore the
   legacy data, not the oracle's behaviour: the report labels them `monolithSide: legacy-rows` (Proposed; open
   question Q1 of the parity design). Values the legacy rows never stored (status, rate basis, annual rate,
   currency, used credit) are `derived`: each cites a match-less registry rule, recorded as used, so `--cutover`
   fails until the rule is approved. Scenarios: `scenarios/loan-migrated.yaml`, `scenarios/customer-migrated.yaml`
   (`migrated:` instead of `steps:`); without `--monolith-db` they are NOT_RUNNABLE and the gate fails.
4. Behaviour parity again just before the flag flip.

## Coverage and known gaps

| Service | Rows | Scenarios | State |
|---|---|---|---|
| svc-ln-loan-lifecycle | LP-01, LP-02 | LN-01..LN-20; LN-M01 (`loan-migrated.yaml`) | runnable; LP-02 needs `--monolith-db` (the backfill snapshot) |
| svc-pay-initiation-settlement | LP-05 | PM-01..PM-16 | runnable |
| svc-cus-profile-kyc | CR-01, CR-02 | CU-01..CU-14; CU-M01 (`customer-migrated.yaml`) | runnable; CR-02 needs `--monolith-db` and the backfill plus step 3a |
| svc-rsk-decisioning | CR-04 | RK-01..RK-14 | runnable |
| svc-cmp-evidence | CR-08 | CP-01..CP-10 | runnable |
| seven svc-of-* services | OF-01..OF-07 | `openfinance.yaml` | runnable |
| svc-pay-recurring-mandates | LP-08 | LP-08-S01..S04, D01..D13, U01..U02 (`recurring-mandates.yaml`) | runnable; needs svc-of-consent-authorization (`--service-url`), the PSU's consents live there |
| svc-pay-request-to-pay | LP-10 | LP-10-S01..S04, D01..D10, D13 (`request-to-pay.yaml`) | runnable |
| svc-pay-bulk-orchestration | LP-09 | LP-09-S01..S03, D01..D14, U01 (`bulk-payments.yaml`) | runnable; needs svc-of-consent-authorization (`--service-url`) for the PSU's INITIATEBULKPAYMENTS consents; steps with `pauseMs` wait for its scheduled processor |
| svc-acc-accounts-ledger | AC-01 | AC-01-S01..S07, D01..D04 (`accounts.yaml`) | runnable; the monolith side is the oracle's adapter over the AmanahFi accounts domain (the monolith has no accounts API); events compared from the ledger outbox (`--service-db svc-acc-accounts-ledger=...`) against what the AmanahFi `Account` registers; `journal.post` is read back on the ledger side only (the monolith has no journal to GET) |

Beside the HTTP rows, a run compares two more facets per scenario (ADR-029 section 2.3):

- domain events: per step, the oracle's recording (`GET /__oracle/events`, on when the oracle runs with
  `ORACLE_PARITY_ENDPOINTS=true`; the harness sends the run's monolith token, a 404 means the recorder is off)
  against every service outbox named in `catalog/stores.yaml` and given as `--service-db ID=JDBC_URL`
  (password only from `PARITY_DB_PASSWORD_<ID upper, - to _>`; a URL carrying `password=` is refused). Both
  windows map through `catalog/events.yaml` to neutral events; a service-only event is ADDED_IN_SERVICE at
  `$events.<name>` (the count) and, per event, at `$events.<name>[i].key` and `$events.<name>[i].<field>` (what
  it carries). The count passes only through a rule that pins it; a leaf passes only through a rule that pins
  that leaf (`$events.<name>[*].key`, `[*].<field>`: a captured id such as `"${loanId}"`, a fixed value, or a
  `shape:` such as `shape:prefixed-uuid` for an id the scenario never sees), and an unpinned leaf is a
  REGRESSION, so a rule that pins only the count accepts the count and nothing beneath it. Every shipped event
  rule pins the key, and the ledger's counterparty legs are held to the clearing account, the posted amount and
  the currency per step. A step's window opens before its `pauseMs`, the next step's starts exactly where the
  previous settled read ended (not at a fresh watermark, so nothing committed between the read and the next
  window is lost), and the settled window after the last step is compared under the step id `~end` (a rule may
  name `SCENARIO/~end`), so what a scheduled processor writes while the harness waits, between steps, or after
  the last step, is compared rather than dropped. Where the monolith
  emits none, a service that writes nothing would compare equal to nothing, so a step says what the services
  side must write: `expectServiceEvents: {name: count}` (the twin of `expectEvents`; every step a count-pinned
  event rule covers carries it), or a scenario does over all its windows (`LP-09-D08`'s one Rejected wherever
  the processor's tick lands); any other count is `SERVICE_EVENT_EXPECTED`, a REGRESSION no rule can accept.
  Basis per row: loan, payment and accounts
  events are those the monolith aggregates register (it never publishes them; the AmanahFi `Account` registers
  plain objects the oracle's accounts adapter hands to the recorder), customer events are published, risk and
  compliance emit none (`events: compared (monolith emits none)`). A monolith type the mapping does not know is
  reported at `$events.unmapped.<type>` and needs a rule of its own (the accounts row has two:
  `AccountMarkedIslamicCompliantEvent`, `CbdcWalletCreatedEvent`). The open finance contexts (`openfinance`,
  `recurringmandates`, `bulkpayments`, `requesttopay`) are listed in `events.yaml` under `monolithEmitsNone`:
  the capabilities the open-finance oracle boots have no event class, so their service outboxes (consent,
  payee, mandates, bulk, request-to-pay in `stores.yaml`) are compared against an empty monolith window
  whatever the core oracle's recorder says; a service `stores.yaml` declares `none` for (ATM, products, the
  three data services) contributes an empty window by declaration (`compared (none ...)`), and a called service
  the file does not mention makes the facet not compared (`svc-x is not in stores.yaml (no outbox, not declared
  none)`).
- stored state: after a write (POST, PUT, PATCH or DELETE unless the route says otherwise) answered 2xx, the
  read in `catalog/state.yaml` is played on each side that accepted it and compared with that side's own command
  response on the paths both share, masked and captured ids aside (`<stepId>~state`); a write with no read-back
  makes the facet `not compared (no read-back for <operation>)`, and a replay held by `sameAs` passes only when
  the stored state is unchanged; a mismatch is `STATE_NOT_PERSISTED`, a REGRESSION on the services side, ORACLE_MISMATCH on
  the monolith side, and no registry rule can accept it. The read is played as the actor `state.yaml` names, or
  as whoever played the write (`actor: ${step.actor}`, the open finance TPP writes), or as the actor a step names
  in `readBackActor` when its reader must differ from its writer; it repeats the write step's own request headers.
  An entry may name the `sides` it is read on (a read only one side has, such as the ledger's `journal.get`: the
  monolith has no journal); the facet's basis then names the operation and the side
  (`... (journal.post: services side only)`), so a one-sided read-back is never mistaken for a two-sided one;
  `services`, the side under test, can never be left out. An entry's `ignore` names paths left out of the
  read-back comparison (never of the step's own comparison): what the answer carries but the store does not
  (`$.Meta.IdempotencyReplay`, the journal's `replay`), as a list for both sides or as `{both: [...], monolith:
  [...], services: [...]}` for one side only (the monolith echoes a collection amount as sent where its store
  keeps the currency scale; the services' stored amount is still compared with their own answer).

The report shape (Proposed, consumers of `parity-report.json` must be told): `scope` is computed
(`response-only` | `mixed` | `full`), `coverage` holds per alignment row and facet (`events`, `state`) a
`status` (`COMPARED` | `NOT_COMPARED` | `NOT_APPLICABLE`), `basis` and `reason` (any NOT_COMPARED scenario of
a row makes the row NOT_COMPARED), and `notCompared` lists one line per row and facet not compared with its
reason (`no --service-db for svc-cus-profile-kyc`, `oracle recorder off`, `context not in events.yaml
compareIn`). A `--cutover` run fails with one gate line per entry of that list, so only a run that compared
every facet of every row is cut-over evidence (governance ruling, 2026-10-08); a run without event sources is
response-only parity and its matrix label must say so. Numbers are compared exactly, scale included: responses are
parsed as BigDecimal without stripping zeros, so 100.00, 100.0 and 100 all differ (ADR-029 section 2.3).

The JDBC adapters are covered by `./gradlew :regression-parity:parity-harness:parityDbTest` with
`PARITY_TEST_PG_URL` set to a superuser URL of a disposable PostgreSQL (it creates and drops only
`parity_test_`-prefixed databases and roles, and fails rather than skips when the database is unreachable); it
is not part of `check`.

## Running it

```bash
./gradlew :regression-parity:parity-harness:parityRun -PparityArgs="\
  --monolith-url http://localhost:8080 \
  --service-url svc-ln-loan-lifecycle=http://localhost:8091 \
  --service-url svc-cus-profile-kyc=http://localhost:8092 \
  --token-endpoint http://localhost:8180/realms/fintechbankx/protocol/openid-connect/token \
  --monolith-of-url http://localhost:8081 \
  --service-url svc-of-personal-financial-data=http://localhost:8101 \
  --out build/regression-parity"
```

Filters: `--context CTX`, `--scenario ID`, `--row ALIGNMENT_ROW` (e.g. `OF-02`). A filter that selects no
scenario is a usage error (exit 2) that lists the known contexts, so a typo cannot pass the gate.

The command takes the monolith URL, the service URLs and the Keycloak token endpoint as parameters, so it
plugs into the cicd-templates `ephemeral-env.yml` workflow and also runs against the shared `compose/` stack.
Keycloak secrets come from `PARITY_SECRET_<CLIENT_ID>`, user passwords from `PARITY_PASSWORD_<ACTOR>`, TPP client
keys from `PARITY_TPP_PRIVATE_JWK` and `PARITY_TPP_OTHER_PRIVATE_JWK` (see "Keycloak mode actors" below).
Without Keycloak, `--local-issuer --issuer-port 9999` serves a JWKS at
`http://127.0.0.1:9999/realms/fintechbankx` and mints realm-shaped tokens; point `OIDC_ISSUER_URI` /
`OIDC_JWK_SET_URI` of both sides at it. Services that call each other (loan to customer) get
client-credentials tokens from its `/protocol/openid-connect/token` (set `OIDC_TOKEN_URI`); their `aud`
lists every `--service-url` id. `--issuer-key-file PATH` keeps the signing key between runs, so services
that cached the JWKS keep accepting tokens.

The monolith side is `regression-parity/monolith-oracle` (`./gradlew :regression-parity:monolith-oracle:installDist`,
then `build/install/monolith-oracle/bin/monolith-oracle` with `ORACLE_PORT`, `OIDC_ISSUER_URI`). Its
`Dockerfile` packages that distribution as the image the ephemeral-env workflow takes as `monolith-image`.
Both sides name a customer by the `customer_id` claim when present (Keycloak's `sub` is a UUID), else `sub`;
the local issuer puts `customer_id` on tokens of actors with the `customer` role.

The open finance side is `regression-parity/open-finance-oracle` (`installDist`, then
`build/install/open-finance-oracle/bin/open-finance-oracle`, same `ORACLE_PORT` / `OIDC_ISSUER_URI` /
`OIDC_JWK_SET_URI`). It serves the seed data of the monolith's in-memory adapters. The monolith verifies no
tokens for these endpoints (its controllers only check the header shapes), so the oracle adds a local stand-in:
data, payee and consent calls need a token from the issuer, sent as `Bearer` or `DPoP`; the `DPoP` proof is
not verified and the TPP is still read from `x-fapi-financial-id`, as in the monolith. `GET /atms` and
`GET /products` are public. Details in `OpenFinanceOracleSecurityConfiguration` and
`OpenFinanceOracleApplication`. Its `Dockerfile` packages the distribution like the monolith oracle's.

It is a second monolith process, so the run takes its URL separately: `--monolith-of-url URL` maps route
service `monolith-of` (all `of.*` operations in `routes/monolith.yaml`). A dedicated flag was chosen over
`--service-url monolith-of=URL` because `--service-url` feeds the services side (and the local issuer's
client audiences); the monolith side gets `{monolith, monolith-of}`. Without the flag the `openfinance`
scenarios are `NOT_RUNNABLE`. `open-finance-oracle`'s `CatalogSelfParityTest` plays every `openfinance`
scenario against two oracles and requires `MATCH` (the monolith oracle's self-parity test skips that context).

DPoP: actors with `dpop: true` get tokens bound to a per-actor EC P-256 key (`cnf.jkt`, RFC 9449) and
`scope: openid profile <scopes>`. Routes with `authScheme: dpop` send `Authorization: DPoP <token>` plus a fresh
proof per request (htm, htu = the request URL without query, iat, jti, ath); other routes send `Bearer`. With
`--token-endpoint`, a DPoP actor sends a proof with its token request and the realm must answer
`token_type: DPoP`; otherwise the actor is `NOT_RUNNABLE` with the reason.

### Keycloak mode actors

With `--token-endpoint` every actor needs a realm identity that is the caller the scenarios assume; an actor the
realm cannot serve is `NOT_RUNNABLE`, which fails the gate. How each kind gets its token (`KeycloakTokenProvider`,
the optional `keycloak:` block in `catalog/actors.yaml`, which names env vars and files only):

| Actor kind | Token | Inputs (FBX_ENV_FILE / environment) |
|---|---|---|
| staff and fixed customers (`banker`, `customer`, `other_customer`, ...) | `password` grant through `parity-suite` | `PARITY_USERNAME_<ACTOR>`, `PARITY_PASSWORD_<ACTOR>`, `PARITY_SECRET_PARITY_SUITE` |
| services (`svc_loan`, `svc_payment`) | `client_credentials` with their own client | `PARITY_SECRET_<CLIENT_ID>` |
| scenario-created customer (`customer_owner`, `keycloak.linkCustomerId`) | before each new subject the harness sets realm user `PARITY_USERNAME_CUSTOMER_OWNER`'s attribute `customer_id` to the captured id (admin API `GET`/`PUT /admin/realms/<realm>/users/{id}` as `parity-suite`, the call the customer service's identity link makes), then the `password` grant; tokens are cached per subject | `PARITY_USERNAME_CUSTOMER_OWNER`, `PARITY_PASSWORD_CUSTOMER_OWNER`, `PARITY_SECRET_PARITY_SUITE` |
| open-finance TPPs (`of_tpp_*`, `keycloak.clientIdEnv` + `clientKeyEnv`/`clientKeyFile`) | `client_credentials` as the TPP's own realm client with `private_key_jwt` (assertion PS256 for RSA keys, ES256 for EC, `kid` header, `iss` = `sub` = client id, `aud` = the issuer, fresh `jti`, `exp` 60 s) and a DPoP proof; the PSU comes from the extra scope `parity-psu-<customer id>` | TPP-001: `PARITY_TPP_CLIENT_ID`, `PARITY_TPP_PRIVATE_JWK`; TPP-002: `PARITY_TPP_OTHER_CLIENT_ID`, `PARITY_TPP_OTHER_PRIVATE_JWK` |

DPoP nonces: a token endpoint answer `400 use_dpop_nonce` with `DPoP-Nonce` is retried once with a new proof
carrying the nonce (and a new client assertion); later proofs carry the newest nonce. A resource server answer
`401` with `WWW-Authenticate: DPoP error="use_dpop_nonce"` and `DPoP-Nonce` is retried once the same way (not when
the step supplies its own `DPoP` header). A second challenge is the result.

Every token is checked before use: customer actors need `customer_id` = their subject; TPP actors need `azp` = their
`clientId` (the TPP the services read from the token) and, if they act for no customer, no `customer_id`. A
mismatch (for example a client named `parity-tpp` instead of `TPP-001`) makes the actor `NOT_RUNNABLE` with the
claim it saw, instead of comparing a different caller. Private keys are read at run time only and never echoed;
`compare-monolith.sh` exports `*_PRIVATE_JWK` lines of `FBX_ENV_FILE` verbatim, because sourcing the unquoted
`KEY=VALUE` file strips the quotes out of JSON.

OF-CON-03 lists the consents of `PSU-PARITY-LIST`, a PSU no seed and no other scenario uses (a realm TPP token
cannot carry a per-run `customer_id`), so in a fresh environment the list holds exactly the consent it creates; a
re-run against the same stack also lists earlier runs' consents, on both sides.

Services-side fixtures for open finance: start svc-of-atm-directory, svc-of-open-products-catalog and
svc-of-payee-verification with their `*_SEED_ENABLED=true` flags, and seed the AIS, metadata and treasury
consents and data of the monolith's in-memory adapters (status AUTHORIZED; CONS-TRSY-001 with entitlement
FULL) into the respective services. See the header of `catalog/scenarios/openfinance.yaml`.

### In the ephemeral environment

`regression-parity/scripts/compare-monolith.sh` is the `test-command` for the cicd-templates
`ephemeral-env.yml` workflow: it maps `FBX_MONOLITH_BASE_URL`, `FBX_BASE_URL_<SERVICE>`, `FBX_OIDC_ISSUER`,
`FBX_ENV_FILE` and `FBX_RESULTS_DIR` to the arguments above (plus `FBX_MONOLITH_OF_BASE_URL` to
`--monolith-of-url` when the open-finance-oracle image runs) and passes extra arguments through. For Keycloak mode, set the workflow's `identity-ref` to a
realm that declares the `customer_id` attribute and the `customer-id` client scope (identity PR #11,
`claude/platform-deployable-tkl0z7`, until it merges). It adds
the parity gate by default. `PARITY_ALLOW_NOT_RUNNABLE=true` adds `--allow-not-runnable`; `PARITY_CUTOVER=true`
adds `--cutover` for the cut-over job and refuses `PARITY_ALLOW_NOT_RUNNABLE`. Both take exactly `true` or `false`;
any other value exits 2. `PARITY_DRY_RUN=true` prints the
arguments instead of running and exits 3, so it can never pass a job (the script's self-test,
`CompareMonolithScriptTest`, uses it). `FBX_REVISION_<NAME>=<sha>` becomes
`--revision <name>=<sha>`, recorded in the report so each result names the commits it tested.
`parity-report.json` records the verdict the CLI exits with (`passed`, `verdict`, `notRunnable`, `mode`, `cutover`,
`gateFailures`, `rulesUsed`), the computed `scope`, the per-row `coverage` and the `notCompared` lines, and for
migrated scenarios `migrated` (`monolithSide: legacy-rows`, the snapshot id, the sample and its seed, the currency).

Its top-level `evidence` object says whether the report may be cited as cut-over evidence:
`{"cutoverEvidence": true|false, "reasons": [...]}`. `cutoverEvidence` is `true` only when the run was `--cutover`,
its gate PASSED and every accepted-difference rule it used is `approved`; otherwise `reasons` names why
(`report-only run (--cutover off)`, `cut-over gate FAILED`, `unapproved rules applied: INT-... (proposed), ...`).
`parity-report.md` then opens with a banner on its first line, before the title:
`> **REPORT-ONLY — not cut-over evidence.** <reasons>` for a run without `--cutover`, or
`> **FAILED — not cut-over evidence.** <reasons>` for a `--cutover` run that failed. A passing `--cutover` run with
only approved rules has no banner. So a report-only run (the ephemeral-environment workflow, `PARITY_CUTOVER=false`),
or any run that applied `proposed` or `pending_decision` rules, is never cited as cut-over evidence. The fields
listed above are unchanged; `evidence` and the banner are additions.

Reports land in `--out` as `parity-report.json` and `parity-report.md`. Exit code 0 = PASSED, or INCOMPLETE under `--allow-not-runnable` (governance ruling: exit 0 for local debugging, so
a CI job must read the `PARITY <verdict>` line or the JSON `verdict`, never only the exit code, and must not set
the flag), 1 = FAILED, 2 = usage or setup error (bad flags, filters that select nothing, or an invalid catalog or registry).

## Ephemeral environment run

`.github/workflows/parity-ephemeral.yml` (Proposed) runs the suite in the cicd-templates `ephemeral-env.yml`
workflow, pinned to a commit of templates PR #11, with `compare-monolith.sh` as its `test-command`. It runs
one lane at a time (`lending`, `payments`, `openfinance`; `max-parallel: 1`, 11264 MiB memory budget), with the
monolith oracle built from the checkout and `parity-fixtures` on. Each lane runs one harness call per alignment row
(the `openfinance` lane runs its whole context), report-only (`PARITY_CUTOVER=false`). The usual gate still sets the
exit code. The template uploads `parity/<row or context>/parity-report.json` and `.md` in the artifact
`ephemeral-env-<lane>-<run id>-<attempt>`.

Dispatch it by hand only. It has no push or pull_request trigger, it must be on the default branch to be
dispatched, and its only input is `lanes`:

```bash
gh workflow run parity-ephemeral.yml --ref master                         # all three lanes
gh workflow run parity-ephemeral.yml --ref master -f lanes='["lending"]'  # one lane
```

What it needs:

- The fbx-ci-env VM, the self-hosted runner for the ephemeral environment (label `fbx-ci-env`), and the repository
  variable `CI_RUNNER_ENV=fbx-ci-env`. The workflow passes that variable to the template as its runner and has no
  `runner` input: the job holds `id-token: write`, so a free-text label must not be able to send it to another
  runner (fbx-ci, `ubuntu-latest`). The job-level `if:` skips the run unless the variable is exactly `fbx-ci-env`,
  so with the variable unset or different nothing runs anywhere (no fallback to `ubuntu-latest`). Rerun the
  governance runner setup script with `--env` to create or repair the VM; `--status` shows its state. With the
  variable set but the VM down, the job waits in the queue.
- Repository variables `PARITY_SERVICE_IMAGES` (`FBX_IMAGE_<SERVICE>=<image@sha256:...>` lines, arm64 or
  multi-arch images) and `PARITY_ECR_PULL_ROLE` (the role ARN the run assumes through OIDC to pull them).
  Variables, not secrets: neither value is a credential.
- Read access to the identity realm. The template downloads it unauthenticated from a private repository, so the
  fetch step fails until the template can read private platform assets (a template change).

Expected red until the next steps land: LP-08, LP-09, LP-10 and the `openfinance` context route to `monolith-of`,
which needs the open-finance oracle running and `FBX_MONOLITH_OF_BASE_URL` exported. LP-02 and CR-02 (migrated
rows, `--monolith-db`) and AC-01 (no lane) are not selected. Events are not compared (no recorder, no `--service-db`),
so the reports are response-only parity.
