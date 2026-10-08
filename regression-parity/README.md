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
| `open-finance-oracle/` | Boots the monolith's open finance capabilities (atm data, product catalog, banking metadata, account information, corporate treasury, payee verification, consent) on their in-memory adapters (Spring Boot 4.0.7 / Spring Framework 7, like `open-finance-infrastructure`). |
| `catalog/scenarios/*.yaml` | Scenarios, one file per context. Each one is keyed to a row of `docs/alignment/monolith-to-repo-alignment.csv` in the enterprise-architecture repo. |
| `catalog/routes/monolith.yaml`, `catalog/routes/services.yaml` | How each neutral operation (`loan.create`, ...) is called on each side: service id, method, path, field renames, defaults such as `currency`. |
| `catalog/actors.yaml` | Callers (banker, customer, service clients...) with realm roles, `sub` and `azp`. |
| `catalog/intentional-differences.yaml` | Accepted behaviour changes, each with an id, a reason and the exact differences it covers. |
| `catalog/ignore.yaml` | Volatile fields that are never compared (timestamps, links). |

## How a comparison works

1. Each step renders its body and path from the scenario variables of that side. Generated ids are captured
   per side (`capture: {loanId: $.loanId}`), so the monolith's `LOAN-1` and the service's `LOAN-9` are
   both compared as `${loanId}`.
2. Bodies are normalized: ignored paths dropped, numbers compared by exact value (`100.00` equals `100`,
   `100.01` does not).
3. Differences are `STATUS`, `VALUE`, `TYPE`, `MISSING_IN_SERVICE` or `ADDED_IN_SERVICE`. Each is looked up
   in the intentional-differences registry.
4. Verdict per scenario, best to worst: `MATCH`, `INTENTIONAL`, `NOT_RUNNABLE` (no route, or no URL for that
   service yet), `ADDITIVE` (unaccepted new field), `REGRESSION`, `ORACLE_MISMATCH` (the monolith did not do
   what the catalog says), `ERROR` (unreachable).
5. Gate: fails on `ADDITIVE`, `REGRESSION`, `ORACLE_MISMATCH` and `ERROR`; with `--require-all`, also on
   `NOT_RUNNABLE`.

## Running it

```bash
./gradlew :regression-parity:parity-harness:parityRun -PparityArgs="\
  --monolith-url http://localhost:8080 \
  --service-url svc-ln-loan-lifecycle=http://localhost:8091 \
  --service-url svc-cus-profile-kyc=http://localhost:8092 \
  --token-endpoint http://localhost:8180/realms/fintechbankx/protocol/openid-connect/token \
  --out build/regression-parity"
```

The command takes the monolith URL, the service URLs and the Keycloak token endpoint as parameters, so it
plugs into the cicd-templates `ephemeral-env.yml` workflow and also runs against the shared `compose/` stack.
Keycloak secrets come from `PARITY_SECRET_<CLIENT_ID>`, user passwords from `PARITY_PASSWORD_<ACTOR>`.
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
`OpenFinanceOracleApplication`.

### In the ephemeral environment

`regression-parity/scripts/compare-monolith.sh` is the `test-command` for the cicd-templates
`ephemeral-env.yml` workflow: it maps `FBX_MONOLITH_BASE_URL`, `FBX_BASE_URL_<SERVICE>`, `FBX_OIDC_ISSUER`,
`FBX_ENV_FILE` and `FBX_RESULTS_DIR` to the arguments above and passes extra arguments through.

Reports land in `--out` as `parity-report.json` and `parity-report.md`. Exit code 0 = gate passed, 1 = failed.
