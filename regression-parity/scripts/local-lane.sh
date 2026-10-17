#!/usr/bin/env bash
# The local parity lane (parity design section 5): one Postgres the operator started, the monolith oracle, the
# five core services and the harness on one machine. Three phases, run in this order:
#
#   regression-parity/scripts/local-lane.sh prepare    drop/create the six databases, create the read-only role
#                                                      (PARITY_RO_ROLE, parity_ro), load the monolith's V1-V4 DDL by
#                                                      file name and the parity-owned legacy seed
#                                                      (catalog/migrated/seed/monolith-data.sql). Then boot the
#                                                      services yourself (their Flyway creates the schemas; outbox
#                                                      relay off, no Kafka) and the oracle with
#                                                      ORACLE_PARITY_ENDPOINTS=true.
#   regression-parity/scripts/local-lane.sh backfill   run-backfill.sh of the loan service, then of the customer
#                                                      service, then scripts/migrated/step-3a.sh (credit reservations
#                                                      for the open legacy loans), then the customer service's
#                                                      db/fixtures/parity_seed_customers.sql (the CUST-* customers
#                                                      the behaviour scenarios assume; not monolith rows). Needs
#                                                      PARITY_SVC_LOAN_DIR and PARITY_SVC_CUSTOMER_DIR (service
#                                                      checkouts). Fails on any non-zero exit.
#   regression-parity/scripts/local-lane.sh run [...]  the harness, one invocation per context (loan, customer,
#                                                      payment, risk, compliance; the harness takes one --context)
#                                                      with every service outbox (--service-db). The loan and
#                                                      customer invocations also get the legacy snapshot
#                                                      (--monolith-db): their contexts hold the migrated scenarios
#                                                      LN-M01 (row LP-02) and CU-M01 (row CR-02), which are
#                                                      NOT_RUNNABLE without it. Extra arguments are passed to every
#                                                      invocation, so a cut-over run is
#                                                        local-lane.sh run --cutover --revision monolith=<sha> --revision <svc>=<sha> ...
#                                                      (--cutover runs whole contexts and refuses --row/--scenario,
#                                                      which is why the lane never filters by row).
#
# Connection: PGHOST (127.0.0.1), PGPORT (5433), PGUSER (postgres); the password only from PGPASSWORD or
# ~/.pgpass (never an argument, never printed). The services are expected to connect as PGUSER too: the
# read-only grants for tables they create later are default privileges FOR ROLE PGUSER.
# Databases: PARITY_DB_PREFIX (parity) gives <prefix>_monolith, _ln, _cus, _pay, _rsk, _cmp; each can be set
# one by one (PARITY_DB_MONOLITH, PARITY_DB_LN, PARITY_DB_CUS, PARITY_DB_PAY, PARITY_DB_RSK, PARITY_DB_CMP).
# Ports: PARITY_ORACLE_PORT (8080), PARITY_PORT_LN (8091), PARITY_PORT_CUS (8092), PARITY_PORT_PAY (8093),
# PARITY_PORT_RSK (8094), PARITY_PORT_CMP (8095), PARITY_ISSUER_PORT (9999); a round-10 lane sets 18080 and
# 18101-18105.
# PARITY_RO_ROLE (parity_ro): the read-only role; a lane that shares a Postgres with others sets its own name.
# PARITY_RO_PASSWORD: that role's password (prepare sets it; run hands it to the harness through
# PARITY_DB_PASSWORD_MONOLITH and PARITY_DB_PASSWORD_SVC_<ID>). Never printed and never an argument: psql reads
# it from the environment (\getenv, psql 15+) inside SQL fed on stdin, the only place psql interpolates :'var'.
# PARITY_CURRENCY: required for backfill and run (ISO 4217, no default: the monolith stored none).
# PARITY_RUN_ID (local-<utc timestamp>), PARITY_OUT (<repo>/build/regression-parity/local-lane).
# PARITY_DRY_RUN=true prints every command it would run, one per line, touches nothing and exits 3, so a dry
# run can never pass as a lane (same convention as compare-monolith.sh). Password-carrying arguments print as
# [redacted].
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
here="$(cd "$(dirname "$0")" && pwd)"

usage() {
  echo "usage: $0 <prepare|backfill|run> [harness arguments for run]" >&2
  exit 2
}
[[ $# -ge 1 ]] || usage
phase="$1"
shift
case "${phase}" in
  prepare|backfill|run) ;;
  *) usage ;;
esac

boolean_env() {
  local name=$1 value=${!1:-false}
  if [[ "${value}" != "true" && "${value}" != "false" ]]; then
    echo "${name} must be true or false, got '${value}'" >&2
    exit 2
  fi
  echo "${value}"
}
dry_run="$(boolean_env PARITY_DRY_RUN)"

export PGHOST="${PGHOST:-127.0.0.1}"
export PGPORT="${PGPORT:-5433}"
export PGUSER="${PGUSER:-postgres}"
prefix="${PARITY_DB_PREFIX:-parity}"
db_monolith="${PARITY_DB_MONOLITH:-${prefix}_monolith}"
db_ln="${PARITY_DB_LN:-${prefix}_ln}"
db_cus="${PARITY_DB_CUS:-${prefix}_cus}"
db_pay="${PARITY_DB_PAY:-${prefix}_pay}"
db_rsk="${PARITY_DB_RSK:-${prefix}_rsk}"
db_cmp="${PARITY_DB_CMP:-${prefix}_cmp}"
oracle_port="${PARITY_ORACLE_PORT:-8080}"
port_ln="${PARITY_PORT_LN:-8091}"
port_cus="${PARITY_PORT_CUS:-8092}"
port_pay="${PARITY_PORT_PAY:-8093}"
port_rsk="${PARITY_PORT_RSK:-8094}"
port_cmp="${PARITY_PORT_CMP:-8095}"
issuer_port="${PARITY_ISSUER_PORT:-9999}"
ro_role="${PARITY_RO_ROLE:-parity_ro}"
if ! [[ "${ro_role}" =~ ^[a-z_][a-z0-9_]*$ ]]; then
  echo "PARITY_RO_ROLE must be a plain lower-case identifier, got '${ro_role}'" >&2
  exit 2
fi

# service id -> database and port, in the order the lane plays them
services=(svc-ln-loan-lifecycle svc-cus-profile-kyc svc-pay-initiation-settlement svc-rsk-decisioning svc-cmp-evidence)
service_dbs=("${db_ln}" "${db_cus}" "${db_pay}" "${db_rsk}" "${db_cmp}")
service_ports=("${port_ln}" "${port_cus}" "${port_pay}" "${port_rsk}" "${port_cmp}")

require_currency() {
  if [[ -z "${PARITY_CURRENCY:-}" ]]; then
    echo "PARITY_CURRENCY is required (ISO 4217, e.g. USD): the monolith stored no currency, so the lane must state one" >&2
    exit 2
  fi
  if ! [[ "${PARITY_CURRENCY}" =~ ^[A-Z]{3}$ ]]; then
    echo "PARITY_CURRENCY must be an ISO 4217 code, got '${PARITY_CURRENCY}'" >&2
    exit 2
  fi
}
require_ro_password() {
  if [[ -z "${PARITY_RO_PASSWORD:-}" ]]; then
    echo "PARITY_RO_PASSWORD is required: the password of the read-only role ${ro_role}" >&2
    exit 2
  fi
}

# Prints (dry run) or runs one command. Any argument carrying a password prints as [redacted].
run_cmd() {
  if [[ "${dry_run}" == "true" ]]; then
    local out=() arg
    for arg in "$@"; do
      if [[ "${arg}" == ro_password=* ]]; then
        out+=("ro_password=[redacted]")
      elif [[ "${arg,,}" == *password=* ]]; then
        out+=("[redacted]")
      else
        out+=("${arg}")
      fi
    done
    printf '%s\n' "${out[*]}"
    return 0
  fi
  "$@"
}
psql_cmd() { run_cmd psql -X -q -v ON_ERROR_STOP=1 -h "${PGHOST}" -p "${PGPORT}" -U "${PGUSER}" "$@"; }
# Runs SQL fed on stdin (psql interpolates :'var' there, never in -c); a dry run prints it as a heredoc.
psql_sql() {
  local sql=$1
  shift
  if [[ "${dry_run}" == "true" ]]; then
    printf '%s\n' "psql -X -q -v ON_ERROR_STOP=1 -h ${PGHOST} -p ${PGPORT} -U ${PGUSER} $* <<SQL" "${sql}" "SQL"
    return 0
  fi
  psql -X -q -v ON_ERROR_STOP=1 -h "${PGHOST}" -p "${PGPORT}" -U "${PGUSER}" "$@" <<<"${sql}"
}
conninfo() { echo "host=${PGHOST} port=${PGPORT} user=${PGUSER} dbname=$1"; }
jdbc_ro() { echo "jdbc:postgresql://${PGHOST}:${PGPORT}/$1?user=${ro_role}"; }

prepare() {
  require_ro_password
  local ddl_dir="${root}/src/main/resources/db/migration"
  local seed="${root}/regression-parity/catalog/migrated/seed/monolith-data.sql"
  local ddl=(V1__Create_customers_table.sql V2__Create_loans_table.sql V3__Create_loan_installments_table.sql V4__Create_payments_table.sql)
  if [[ "${dry_run}" != "true" ]]; then
    local f
    for f in "${ddl[@]}"; do [[ -f "${ddl_dir}/${f}" ]] || { echo "missing monolith DDL ${ddl_dir}/${f}" >&2; exit 2; }; done
    [[ -f "${seed}" ]] || { echo "missing legacy seed ${seed}" >&2; exit 2; }
  fi
  run_cmd pg_isready -h "${PGHOST}" -p "${PGPORT}"

  local db
  for db in "${db_monolith}" "${service_dbs[@]}"; do
    psql_cmd -d postgres -c "DROP DATABASE IF EXISTS ${db}" -c "CREATE DATABASE ${db}"
  done

  # the read-only role: LOGIN, every transaction read-only by default, SELECT only. The password comes from
  # the environment into a psql variable (never argv, never shell-quoted into SQL) and the statement is
  # generated server-side (\gexec), CREATE or ALTER as the role exists or not.
  psql_sql "\\getenv ro_password PARITY_RO_PASSWORD
SELECT CASE WHEN EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${ro_role}')
            THEN format('ALTER ROLE %I WITH LOGIN PASSWORD %L', '${ro_role}', :'ro_password')
            ELSE format('CREATE ROLE %I LOGIN PASSWORD %L', '${ro_role}', :'ro_password') END \\gexec
ALTER ROLE ${ro_role} SET default_transaction_read_only = on;" -d postgres

  # service databases: the schemas appear when the services' Flyway runs, so the SELECT grant is a default
  # privilege for whatever PGUSER creates there later
  for db in "${service_dbs[@]}"; do
    psql_cmd -d postgres -c "GRANT CONNECT ON DATABASE ${db} TO ${ro_role}"
    psql_cmd -d "${db}" \
      -c "ALTER DEFAULT PRIVILEGES FOR ROLE ${PGUSER} GRANT USAGE ON SCHEMAS TO ${ro_role}" \
      -c "ALTER DEFAULT PRIVILEGES FOR ROLE ${PGUSER} GRANT SELECT ON TABLES TO ${ro_role}"
  done

  # the legacy snapshot: the monolith's own DDL by file name (the directory holds two V1-V3 each), then the seed
  local args=()
  local f
  for f in "${ddl[@]}"; do args+=(-f "${ddl_dir}/${f}"); done
  psql_cmd -d "${db_monolith}" "${args[@]}" -f "${seed}"
  psql_cmd -d postgres -c "GRANT CONNECT ON DATABASE ${db_monolith} TO ${ro_role}"
  psql_cmd -d "${db_monolith}" \
    -c "GRANT USAGE ON SCHEMA public TO ${ro_role}" \
    -c "GRANT SELECT ON ALL TABLES IN SCHEMA public TO ${ro_role}"
}

backfill() {
  require_currency
  local loan_dir="${PARITY_SVC_LOAN_DIR:-}" customer_dir="${PARITY_SVC_CUSTOMER_DIR:-}"
  [[ -n "${loan_dir}" && -n "${customer_dir}" ]] || { echo "PARITY_SVC_LOAN_DIR and PARITY_SVC_CUSTOMER_DIR (service checkouts) are required" >&2; exit 2; }
  local d
  for d in "${loan_dir}" "${customer_dir}"; do
    [[ -x "${d}/db/backfill/run-backfill.sh" ]] || { echo "${d}/db/backfill/run-backfill.sh not found or not executable" >&2; exit 2; }
  done
  local fixture="${customer_dir}/db/fixtures/parity_seed_customers.sql"
  [[ -f "${fixture}" ]] || { echo "${fixture} not found: the behaviour scenarios need the customer service's CUST-* fixture" >&2; exit 2; }
  run_cmd pg_isready -h "${PGHOST}" -p "${PGPORT}"
  run_cmd "${loan_dir}/db/backfill/run-backfill.sh" "$(conninfo "${db_monolith}")" "$(conninfo "${db_ln}")" "${PARITY_CURRENCY}"
  run_cmd "${customer_dir}/db/backfill/run-backfill.sh" "$(conninfo "${db_monolith}")" "$(conninfo "${db_cus}")" "${PARITY_CURRENCY}"
  run_cmd "${here}/migrated/step-3a.sh" "$(conninfo "${db_monolith}")" "$(conninfo "${db_cus}")" "${PARITY_CURRENCY}"
  # the CUST-* customers of the behaviour scenarios (customer README: parity environments only, re-runnable, one
  # transaction); they carry no legacy id, so step 3a and the backfill reconciliation leave them alone
  psql_cmd -d "${db_cus}" -1 -f "${fixture}"
}

run() {
  require_currency
  require_ro_password
  local run_id="${PARITY_RUN_ID:-local-$(date -u +%Y%m%dT%H%M%SZ)}"
  local out="${PARITY_OUT:-${root}/build/regression-parity/local-lane}"
  local harness="${root}/regression-parity/parity-harness/build/install/parity-harness/bin/parity-harness"

  # the harness reads passwords from the environment only (never from a URL)
  export PARITY_DB_PASSWORD_MONOLITH="${PARITY_RO_PASSWORD}"
  local i
  for i in "${!services[@]}"; do
    local var="PARITY_DB_PASSWORD_$(echo "${services[$i]}" | tr '[:lower:]-' '[:upper:]_')"
    export "${var}=${PARITY_RO_PASSWORD}"
  done

  local common=(--catalog "${root}/regression-parity/catalog" --local-issuer --issuer-port "${issuer_port}"
                --currency "${PARITY_CURRENCY}" --run-id "${run_id}"
                --monolith-url "http://127.0.0.1:${oracle_port}")
  for i in "${!services[@]}"; do
    common+=(--service-url "${services[$i]}=http://127.0.0.1:${service_ports[$i]}")
  done
  for i in "${!services[@]}"; do
    common+=(--service-db "${services[$i]}=$(jdbc_ro "${service_dbs[$i]}")")
  done

  if [[ "${dry_run}" != "true" ]]; then
    (cd "${root}" && ./gradlew --no-daemon -q :regression-parity:parity-harness:installDist)
  fi
  local status=0
  # one invocation per context (the harness takes a single --context). The loan and customer contexts hold the
  # migrated scenarios (LN-M01 for LP-02, CU-M01 for CR-02), whose monolith side is the legacy snapshot, so those
  # two also get --monolith-db; a context run is what --cutover accepts (it refuses --row and --scenario).
  local ctx
  for ctx in loan customer payment risk compliance; do
    local legacy=()
    case "${ctx}" in
      loan|customer) legacy=(--monolith-db "$(jdbc_ro "${db_monolith}")") ;;
    esac
    if [[ "${dry_run}" == "true" ]]; then
      printf '%s\n' "${harness}" "${common[@]}" --context "${ctx}" "${legacy[@]}" --out "${out}/${ctx}" "$@"
    else
      "${harness}" "${common[@]}" --context "${ctx}" "${legacy[@]}" --out "${out}/${ctx}" "$@" || status=$?
    fi
  done
  return "${status}"
}

"${phase}" "$@"
if [[ "${dry_run}" == "true" ]]; then
  # exits 3, never 0: a dry run is not a lane, so a job that sets it by mistake cannot go green
  echo "PARITY_DRY_RUN: commands printed, nothing run" >&2
  exit 3
fi
