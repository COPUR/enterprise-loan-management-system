-- Row CR-02: a migrated customer as the customer service answers GET /api/v1/customers/{customerId}, projected
-- from the monolith-shaped rows at the backfill snapshot (parity design section 1.2). Contract: one row per
-- customer, columns key text, body jsonb, one parameter (the run's currency; unused here but bound once, as
-- every projection does). createdAt / lastModifiedAt are never compared (ignore.yaml), so omitted.
--
-- legacy fields: firstName / lastName (name, surname), creditLimit; email, phoneNumber, creditScore and
--   monthlyIncome are legacy-null and must come back null (the monolith never stored them)
-- derived fields: usedCredit and availableCredit from runbook step 3a (one reservation per open loan, its
--   principal; customers.used_credit_limit is never copied, F6), status (INT-CR02-KYC-MIGRATED)
WITH run AS (SELECT ?::text AS currency),
open_loans AS (
    SELECT customer_id, coalesce(sum(loan_amount), 0.00) AS reserved
      FROM loans
     WHERE NOT is_paid
     GROUP BY customer_id
)
SELECT c.id::text AS key,
       json_build_object(
           'customerId',      c.id::text,
           'firstName',       c.name,
           'lastName',        c.surname,
           'email',           NULL,
           'phoneNumber',     NULL,
           'creditLimit',     c.credit_limit,
           'usedCredit',      coalesce(o.reserved, 0.00),
           'availableCredit', c.credit_limit - coalesce(o.reserved, 0.00),
           'status',          'ACTIVE',
           'creditScore',     NULL,
           'monthlyIncome',   NULL
       )::jsonb AS body
  FROM customers c
  LEFT JOIN open_loans o ON o.customer_id = c.id
 ORDER BY c.id;
