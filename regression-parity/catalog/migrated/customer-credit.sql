-- Row CR-02: the credit position as the customer service answers GET /api/v1/customers/{customerId}/credit
-- (services only; the monolith has no such read). Same snapshot and same step-3a derivation as customer-get.sql.
-- Contract: one row per customer, columns key text, body jsonb, one parameter (the run's currency).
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
           'currency',        (SELECT currency FROM run),
           'creditLimit',     c.credit_limit,
           'usedCredit',      coalesce(o.reserved, 0.00),
           'availableCredit', c.credit_limit - coalesce(o.reserved, 0.00)
       )::jsonb AS body
  FROM customers c
  LEFT JOIN open_loans o ON o.customer_id = c.id
 ORDER BY c.id;
