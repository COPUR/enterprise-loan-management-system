-- fixture: never executed by test; the JDBC adapter is covered by parityDbTest
SELECT l.id AS key, json_build_object('loanId', l.id, 'principalAmount', l.loan_amount, 'currency', ?::text) AS body
FROM loans l
