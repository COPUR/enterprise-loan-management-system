#!/usr/bin/env bash
# Runbook step 3a of the customer data split, as the customer runbook describes it (parity copy until the
# customer squad ships one): the monolith's credit position never reached a table (used credit moved in an
# in-memory map; customers.used_credit_limit is a seed value), so after the backfill every migrated customer
# starts at used_credit = 0. This script rebuilds the position from the monolith's open loans:
#
#   one credit_reservation row per unpaid monolith loan: customer_id = loans.customer_id, reference = loans.id,
#   reserved_amount = loans.loan_amount, released_amount = 0, currency = the run's currency;
#   then customer.used_credit = the sum of the customer's open reservations (migrated customers only).
#
# Re-runnable: an existing (customer_id, reference) row is left alone and used_credit is recomputed from the
# rows. The customer's version is not bumped, so a later backfill re-run leaves used_credit as set here.
#
#   regression-parity/scripts/migrated/step-3a.sh <monolith-conninfo> <customer-service-conninfo> <currency>
#
# <currency> is required (ISO 4217), as for run-backfill.sh: the monolith stored none. Passwords come from
# PGPASSWORD or ~/.pgpass, never from arguments. PARITY_CUSTOMER_SCHEMA (sc_cus_profile_kyc) names the
# service schema. PARITY_DRY_RUN=true prints the commands it would run and exits 3.
set -euo pipefail

if [ "$#" -ne 3 ]; then
  echo "usage: $0 <monolith-conninfo> <customer-service-conninfo> <currency>   (ISO 4217, required; e.g. USD)" >&2
  exit 2
fi
source_db="$1"
target_db="$2"
currency="$3"
schema="${PARITY_CUSTOMER_SCHEMA:-sc_cus_profile_kyc}"
if ! [[ "$currency" =~ ^[A-Z]{3}$ ]]; then
  echo "currency must be an ISO 4217 code, got '$currency'" >&2
  exit 2
fi
if [[ "${source_db,,}" == *password=* || "${target_db,,}" == *password=* ]]; then
  echo "conninfo must not carry a password; use PGPASSWORD or ~/.pgpass" >&2
  exit 2
fi
dry_run="${PARITY_DRY_RUN:-false}"
if [[ "${dry_run}" != "true" && "${dry_run}" != "false" ]]; then
  echo "PARITY_DRY_RUN must be true or false, got '${dry_run}'" >&2
  exit 2
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
export_sql="BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
\\copy (SELECT id, customer_id, loan_amount FROM loans WHERE NOT is_paid ORDER BY id) TO '$work/open_loans.csv' WITH (FORMAT csv, HEADER true)
COMMIT;"
apply_sql="BEGIN;
CREATE TEMP TABLE open_loans (loan_id text PRIMARY KEY, customer_id bigint NOT NULL, loan_amount numeric(19,2) NOT NULL);
\\copy open_loans FROM '$work/open_loans.csv' WITH (FORMAT csv, HEADER true)
INSERT INTO ${schema}.credit_reservation
       (reservation_id, customer_id, reference, currency, reserved_amount, released_amount, created_at, updated_at)
SELECT gen_random_uuid(), o.customer_id::text, o.loan_id, :'currency', o.loan_amount, 0, now(), now()
  FROM open_loans o
  JOIN ${schema}.customer c ON c.customer_id = o.customer_id::text
ON CONFLICT (customer_id, reference) DO NOTHING;
UPDATE ${schema}.customer c
   SET used_credit = coalesce((SELECT sum(r.reserved_amount - r.released_amount)
                                 FROM ${schema}.credit_reservation r WHERE r.customer_id = c.customer_id), 0)
 WHERE c.legacy_customer_id IS NOT NULL;
COMMIT;"
# 1. open loans whose customer the service does not hold; 2. migrated customers whose used_credit is not their
# open sum; 3. open loans without a reservation. All must be 0.
verify_sql="SELECT (SELECT count(*) FROM open_loans o WHERE NOT EXISTS (SELECT 1 FROM ${schema}.customer c WHERE c.customer_id = o.customer_id::text))
    || '|' || (SELECT count(*) FROM ${schema}.customer c WHERE c.legacy_customer_id IS NOT NULL
                  AND c.used_credit <> coalesce((SELECT sum(r.reserved_amount - r.released_amount) FROM ${schema}.credit_reservation r WHERE r.customer_id = c.customer_id), 0))
    || '|' || (SELECT count(*) FROM open_loans o WHERE NOT EXISTS (SELECT 1 FROM ${schema}.credit_reservation r WHERE r.customer_id = o.customer_id::text AND r.reference = o.loan_id))
    || '|' || (SELECT count(*) FROM open_loans)"

# The two psql commands, printed by the dry run exactly as the real run uses them. The apply-and-verify
# command is quiet (-q) and unaligned (-At): its output is parsed as the figures, and without -q the
# transaction's command tags (BEGIN, INSERT, UPDATE, COMMIT) would land there and fail the check on applied
# data.
export_cmd=(psql -X -q -v ON_ERROR_STOP=1 "$source_db")
apply_cmd=(psql -X -q -At -v ON_ERROR_STOP=1 -v currency="$currency" "$target_db")

if [[ "${dry_run}" == "true" ]]; then
  printf '%s\n' "${export_cmd[*]} <<SQL" "${export_sql}" "SQL" \
                "${apply_cmd[*]} <<SQL" "${apply_sql}" "${verify_sql}" "SQL"
  echo "PARITY_DRY_RUN: commands printed, nothing run" >&2
  exit 3
fi

echo "Exporting the monolith's open loans (read-only snapshot)..."
"${export_cmd[@]}" <<SQL
${export_sql}
SQL

echo "Rebuilding credit reservations and used_credit in ${schema}..."
# the temp table outlives the apply transaction (session scope), so the check reads it after the COMMIT
figures="$("${apply_cmd[@]}" <<SQL
${apply_sql}
${verify_sql};
SQL
)"
IFS='|' read -r unknown_customers wrong_positions missing_reservations open_loans <<< "$figures"
echo "open monolith loans: ${open_loans}; loans of unknown customers: ${unknown_customers}; customers off their open sum: ${wrong_positions}; loans without reservation: ${missing_reservations}"
if [[ "${unknown_customers}" != "0" || "${wrong_positions}" != "0" || "${missing_reservations}" != "0" ]]; then
  echo "STEP 3a FAILED: used_credit does not equal the open reservations for every migrated customer" >&2
  exit 1
fi
echo "Step 3a reconciled."
