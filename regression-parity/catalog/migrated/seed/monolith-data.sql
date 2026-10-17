-- Deterministic legacy data for the local parity lane (parity design section 1.3). Loaded by
-- scripts/local-lane.sh prepare into the monolith-shaped database (parity_monolith, public schema) after the
-- monolith's own V1-V4 DDL, so every CHECK, FK and trigger of the real schema applies. Parity-owned: nothing
-- here is production data. Re-runnable: it empties the five tables first.
--
-- customers 1-6: both credit_limit boundaries (1000.00, 1000000.00); every used_credit_limit is non-zero and
--   must be ignored by the backfill (the monolith never writes it, F6): used credit is rebuilt by step 3a
-- loans:
--   A  customer 1, 6000.00 at 0.100 over 6   = 6 x 1100.00, all paid (is_paid stored)
--   B  customer 4, 12000.00 at 0.200 over 12 = 12 x 1200.00, 3 paid through two payments (one with a 10.00
--      early discount, one with a 5.00 late penalty), 9 open
--   C  customer 5, 21600.00 at 0.500 over 24 = 24 x 1350.00, none paid, one FAILED payment
--   D  customer 1, 10000.00 at 0.200 over 9  = 9 x 1333.33 (schedule sums to 11999.97, not 12000.00: the read
--      must show the legacy figure), none paid
--   E  customer 3, 3000.00 at 0.100 over 6   = 6 x 550.00, paid through the trigger path (loans.is_paid set by
--      check_loan_fully_paid when the last installment is marked paid)
--   F1, F2  customer 6, two open loans (12 x 1100.00 and 6 x 2200.00) for step 3a: used credit 24000.00
-- No INITIATED or PROCESSING payments: the backfill refuses them.
BEGIN;

TRUNCATE payment_installments, payments, loan_installments, loans, customers RESTART IDENTITY CASCADE;

INSERT INTO customers (id, name, surname, credit_limit, used_credit_limit, created_at, updated_at, version) VALUES
    (1, 'Ada',      'Lovelace',  100000.00,  12345.67, TIMESTAMP '2024-11-01 08:00:00', TIMESTAMP '2024-11-01 08:00:00', 0),
    (2, 'Grace',    'Hopper',      1000.00,    999.99, TIMESTAMP '2024-11-02 08:00:00', TIMESTAMP '2024-11-02 08:00:00', 0),
    (3, 'Linus',    'Torvalds', 1000000.00, 250000.00, TIMESTAMP '2024-11-03 08:00:00', TIMESTAMP '2024-11-03 08:00:00', 0),
    (4, 'Margaret', 'Hamilton',   50000.00,      1.00, TIMESTAMP '2024-11-04 08:00:00', TIMESTAMP '2024-11-04 08:00:00', 0),
    (5, 'Edsger',   'Dijkstra',   25000.00,  20000.00, TIMESTAMP '2024-11-05 08:00:00', TIMESTAMP '2024-11-05 08:00:00', 0),
    (6, 'Barbara',  'Liskov',    200000.00,   5000.00, TIMESTAMP '2024-11-06 08:00:00', TIMESTAMP '2024-11-06 08:00:00', 0);
SELECT setval('customers_id_seq', 6);

INSERT INTO loans (id, customer_id, loan_amount, number_of_installments, interest_rate, create_date, is_paid) VALUES
    ('aaaaaaaa-0000-4000-8000-0000000000a1', 1,  6000.00,  6, 0.100, TIMESTAMP '2025-01-15 09:00:00', TRUE),
    ('bbbbbbbb-0000-4000-8000-0000000000b1', 4, 12000.00, 12, 0.200, TIMESTAMP '2025-02-10 09:00:00', FALSE),
    ('cccccccc-0000-4000-8000-0000000000c1', 5, 21600.00, 24, 0.500, TIMESTAMP '2025-03-05 09:00:00', FALSE),
    ('dddddddd-0000-4000-8000-0000000000d1', 1, 10000.00,  9, 0.200, TIMESTAMP '2025-04-20 09:00:00', FALSE),
    ('eeeeeeee-0000-4000-8000-0000000000e1', 3,  3000.00,  6, 0.100, TIMESTAMP '2025-05-01 09:00:00', FALSE),
    ('ffffffff-0000-4000-8000-0000000000f1', 6, 12000.00, 12, 0.100, TIMESTAMP '2025-06-01 09:00:00', FALSE),
    ('ffffffff-0000-4000-8000-0000000000f2', 6, 12000.00,  6, 0.100, TIMESTAMP '2025-06-15 09:00:00', FALSE);

-- installment ids: the loan id with the second group replaced by the installment number
-- A: all six paid
INSERT INTO loan_installments (id, loan_id, amount, paid_amount, due_date, payment_date, is_paid)
SELECT 'aaaaaaaa-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000a1', 'aaaaaaaa-0000-4000-8000-0000000000a1',
       1100.00, 1100.00, (DATE '2025-01-15' + make_interval(months => n))::date,
       TIMESTAMP '2025-01-15 09:00:00' + make_interval(months => n), TRUE
  FROM generate_series(1, 6) AS n;
-- B: 1-3 paid, 4-12 open
INSERT INTO loan_installments (id, loan_id, amount, paid_amount, due_date, payment_date, is_paid)
SELECT 'bbbbbbbb-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000b1', 'bbbbbbbb-0000-4000-8000-0000000000b1',
       1200.00, CASE WHEN n <= 3 THEN 1200.00 ELSE 0.00 END, (DATE '2025-02-10' + make_interval(months => n))::date,
       CASE WHEN n <= 3 THEN TIMESTAMP '2025-02-10 09:00:00' + make_interval(months => n) END, n <= 3
  FROM generate_series(1, 12) AS n;
-- C: 24 open
INSERT INTO loan_installments (id, loan_id, amount, paid_amount, due_date, payment_date, is_paid)
SELECT 'cccccccc-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000c1', 'cccccccc-0000-4000-8000-0000000000c1',
       1350.00, 0.00, (DATE '2025-03-05' + make_interval(months => n))::date, NULL, FALSE
  FROM generate_series(1, 24) AS n;
-- D: 9 x 1333.33 open (11999.97 in total)
INSERT INTO loan_installments (id, loan_id, amount, paid_amount, due_date, payment_date, is_paid)
SELECT 'dddddddd-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000d1', 'dddddddd-0000-4000-8000-0000000000d1',
       1333.33, 0.00, (DATE '2025-04-20' + make_interval(months => n))::date, NULL, FALSE
  FROM generate_series(1, 9) AS n;
-- E: inserted open, then paid below so the trigger sets loans.is_paid
INSERT INTO loan_installments (id, loan_id, amount, paid_amount, due_date, payment_date, is_paid)
SELECT 'eeeeeeee-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000e1', 'eeeeeeee-0000-4000-8000-0000000000e1',
       550.00, 0.00, (DATE '2025-05-01' + make_interval(months => n))::date, NULL, FALSE
  FROM generate_series(1, 6) AS n;
-- F1, F2: open
INSERT INTO loan_installments (id, loan_id, amount, paid_amount, due_date, payment_date, is_paid)
SELECT 'ffffffff-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000f1', 'ffffffff-0000-4000-8000-0000000000f1',
       1100.00, 0.00, (DATE '2025-06-01' + make_interval(months => n))::date, NULL, FALSE
  FROM generate_series(1, 12) AS n;
INSERT INTO loan_installments (id, loan_id, amount, paid_amount, due_date, payment_date, is_paid)
SELECT 'ffffffff-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000f2', 'ffffffff-0000-4000-8000-0000000000f2',
       2200.00, 0.00, (DATE '2025-06-15' + make_interval(months => n))::date, NULL, FALSE
  FROM generate_series(1, 6) AS n;

-- payments (ids: the loan id with the second group p0NN)
INSERT INTO payments (id, loan_id, payment_amount, payment_date, payment_status, installments_paid, total_discount, total_penalty, is_loan_fully_paid) VALUES
    ('aaaaaaaa-p001-4000-8000-0000000000a1', 'aaaaaaaa-0000-4000-8000-0000000000a1', 6600.00, TIMESTAMP '2025-07-15 10:00:00', 'COMPLETED', 6, 0.00,  0.00, TRUE),
    ('bbbbbbbb-p001-4000-8000-0000000000b1', 'bbbbbbbb-0000-4000-8000-0000000000b1', 2390.00, TIMESTAMP '2025-04-01 10:00:00', 'COMPLETED', 2, 10.00, 0.00, FALSE),
    ('bbbbbbbb-p002-4000-8000-0000000000b1', 'bbbbbbbb-0000-4000-8000-0000000000b1', 1205.00, TIMESTAMP '2025-05-20 10:00:00', 'COMPLETED', 1, 0.00,  5.00, FALSE),
    ('cccccccc-p001-4000-8000-0000000000c1', 'cccccccc-0000-4000-8000-0000000000c1', 1350.00, TIMESTAMP '2025-04-10 10:00:00', 'FAILED',    0, 0.00,  0.00, FALSE),
    ('eeeeeeee-p001-4000-8000-0000000000e1', 'eeeeeeee-0000-4000-8000-0000000000e1', 3300.00, TIMESTAMP '2025-11-01 10:00:00', 'COMPLETED', 6, 0.00,  0.00, TRUE);

INSERT INTO payment_installments (payment_id, installment_id)
SELECT 'aaaaaaaa-p001-4000-8000-0000000000a1', 'aaaaaaaa-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000a1' FROM generate_series(1, 6) AS n;
INSERT INTO payment_installments (payment_id, installment_id)
SELECT 'bbbbbbbb-p001-4000-8000-0000000000b1', 'bbbbbbbb-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000b1' FROM generate_series(1, 2) AS n;
INSERT INTO payment_installments (payment_id, installment_id) VALUES
    ('bbbbbbbb-p002-4000-8000-0000000000b1', 'bbbbbbbb-0003-4000-8000-0000000000b1');
INSERT INTO payment_installments (payment_id, installment_id)
SELECT 'eeeeeeee-p001-4000-8000-0000000000e1', 'eeeeeeee-' || lpad(n::text, 4, '0') || '-4000-8000-0000000000e1' FROM generate_series(1, 6) AS n;

-- E: the trigger path. Marking the installments paid makes check_loan_fully_paid set loans.is_paid.
UPDATE loan_installments
   SET paid_amount = amount, payment_date = TIMESTAMP '2025-11-01 10:00:00', is_paid = TRUE
 WHERE loan_id = 'eeeeeeee-0000-4000-8000-0000000000e1';

COMMIT;
