-- Row LP-02: a migrated loan as the loan service answers GET /api/v1/loans/{loanId}, projected from the
-- monolith-shaped rows at the backfill snapshot (parity design section 1.2). Written from V2-V4 semantics and
-- the runbook data mapping, independently of 02_transform_into_loan_service.sql, so the read path is checked
-- against a second statement of the same mapping. Contract: one row per loan, columns key text, body jsonb,
-- one parameter (the run's currency). createdAt / lastModifiedAt are never compared (ignore.yaml), so omitted.
--
-- legacy fields (compared exactly, scale included): principalAmount, flatTotalRate, termInMonths,
--   monthlyPayment (the first installment), outstandingBalance (what is still due on unpaid installments,
--   principal plus flat interest; while the backfill is principal-only the open seed loans differ and
--   INT-LN-MIGRATED-PRINCIPAL-ONLY pins both figures per loan), applicationDate (create_date)
-- derived fields (the scenario names the rule that documents each): status, rateBasis, annualInterestRate, currency,
--   approvalDate and disbursementDate (= create_date: loans were disbursed on creation), maturityDate
--   (create_date + number_of_installments months); the monolith stored none of the three (INT-LP02-DATES)
WITH run AS (SELECT ?::text AS currency),
inst AS (
    SELECT loan_id, amount, paid_amount, is_paid,
           row_number() OVER (PARTITION BY loan_id ORDER BY due_date, id) AS n
      FROM loan_installments
)
SELECT l.id AS key,
       json_build_object(
           'loanId',             l.id,
           'customerId',         l.customer_id::text,
           'principalAmount',    l.loan_amount,
           'annualInterestRate', round(l.interest_rate * 100 * 12 / l.number_of_installments, 4),
           'rateBasis',          'FLAT_TOTAL',
           'flatTotalRate',      l.interest_rate,
           'currency',           (SELECT currency FROM run),
           'termInMonths',       l.number_of_installments,
           'status',             CASE WHEN l.is_paid THEN 'FULLY_PAID' ELSE 'DISBURSED' END,
           'applicationDate',    l.create_date::date,
           'approvalDate',       l.create_date::date,
           'disbursementDate',   l.create_date::date,
           'maturityDate',       (l.create_date + make_interval(months => l.number_of_installments))::date,
           'outstandingBalance', (SELECT coalesce(sum(amount - paid_amount), 0.00) FROM inst WHERE inst.loan_id = l.id AND NOT is_paid),
           'monthlyPayment',     (SELECT amount FROM inst WHERE inst.loan_id = l.id AND n = 1)
       )::jsonb AS body
  FROM loans l
 ORDER BY l.id;
