-- ELMS-23 (CB-02/03): track per-wallet UTC daily spend alongside KYC tier caps.
ALTER TABLE cbdc_ledger_wallets ADD COLUMN IF NOT EXISTS daily_spent_minor NUMERIC(38, 0) NOT NULL DEFAULT 0;
ALTER TABLE cbdc_ledger_wallets ADD COLUMN IF NOT EXISTS daily_spent_date DATE;
