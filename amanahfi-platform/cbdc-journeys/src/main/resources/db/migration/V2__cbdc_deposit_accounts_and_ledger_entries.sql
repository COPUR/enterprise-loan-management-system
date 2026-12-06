CREATE TABLE IF NOT EXISTS cbdc_deposit_accounts (
    deposit_account_id VARCHAR(128) PRIMARY KEY,
    lfi_code VARCHAR(64) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    balance_minor NUMERIC(38, 0) NOT NULL,
    debit_count BIGINT NOT NULL DEFAULT 0,
    version BIGINT
);

CREATE INDEX IF NOT EXISTS idx_cbdc_deposit_lfi
    ON cbdc_deposit_accounts (lfi_code);

CREATE TABLE IF NOT EXISTS cbdc_ledger_entries (
    entry_id VARCHAR(128) PRIMARY KEY,
    execution_id VARCHAR(128) NOT NULL,
    entry_type VARCHAR(32) NOT NULL,
    wallet_id VARCHAR(128) NOT NULL,
    deposit_account_id VARCHAR(128) NOT NULL,
    amount_minor NUMERIC(38, 0) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    balance_after_minor NUMERIC(38, 0) NOT NULL,
    traceparent VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_cbdc_ledger_wallet_time
    ON cbdc_ledger_entries (wallet_id, occurred_at, entry_id);

CREATE INDEX IF NOT EXISTS idx_cbdc_ledger_execution
    ON cbdc_ledger_entries (execution_id);

CREATE INDEX IF NOT EXISTS idx_cbdc_ledger_deposit_time
    ON cbdc_ledger_entries (deposit_account_id, occurred_at);
