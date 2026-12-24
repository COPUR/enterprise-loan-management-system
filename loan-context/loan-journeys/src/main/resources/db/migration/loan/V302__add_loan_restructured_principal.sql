ALTER TABLE loan_service.loans
    ADD COLUMN IF NOT EXISTS restructured_principal NUMERIC(19, 2);
