ALTER TABLE cbdc_ledger_wallets ALTER COLUMN linked_deposit_account_id DROP NOT NULL;

ALTER TABLE cbdc_ledger_entries ALTER COLUMN deposit_account_id DROP NOT NULL;
ALTER TABLE cbdc_ledger_entries ADD COLUMN IF NOT EXISTS transfer_id VARCHAR(128);
CREATE INDEX IF NOT EXISTS idx_cbdc_ledger_transfer
    ON cbdc_ledger_entries (transfer_id);

ALTER TABLE cbdc_journey_audits ALTER COLUMN mandate_id DROP NOT NULL;
CREATE INDEX IF NOT EXISTS idx_cbdc_audits_wallet_decision
    ON cbdc_journey_audits (wallet_id, decision, occurred_at);

CREATE TABLE IF NOT EXISTS cbdc_incoming_transfers (
    transfer_id VARCHAR(128) PRIMARY KEY,
    execution_id VARCHAR(128) NOT NULL,
    target_wallet_id VARCHAR(128) NOT NULL,
    sender_ref VARCHAR(128) NOT NULL,
    amount_minor NUMERIC(38, 0) NOT NULL,
    credited_wallet_minor NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor NUMERIC(38, 0) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    audit_id VARCHAR(128) NOT NULL,
    traceparent VARCHAR(64) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    response_json TEXT,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_cbdc_incoming_wallet_time
    ON cbdc_incoming_transfers (target_wallet_id, occurred_at);
