CREATE TABLE IF NOT EXISTS cbdc_p2p_transfers (
    transfer_id           VARCHAR(128) PRIMARY KEY,
    execution_id          VARCHAR(128) NOT NULL,
    sender_wallet_id      VARCHAR(128) NOT NULL,
    recipient_wallet_id   VARCHAR(128) NOT NULL,
    idempotency_key       VARCHAR(128) NOT NULL,
    amount_minor          NUMERIC(38, 0) NOT NULL,
    currency              VARCHAR(3) NOT NULL,
    status                VARCHAR(32) NOT NULL,
    confirmation_event_id VARCHAR(64) NOT NULL,
    audit_id              VARCHAR(128) NOT NULL,
    traceparent           VARCHAR(64) NOT NULL,
    req_hash              VARCHAR(64) NOT NULL,
    response_json         TEXT,
    occurred_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_p2p_sender_idem UNIQUE (sender_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_p2p_amount_positive CHECK (amount_minor > 0),
    CONSTRAINT chk_cbdc_p2p_distinct_wallets CHECK (sender_wallet_id <> recipient_wallet_id)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_p2p_sender_time
    ON cbdc_p2p_transfers (sender_wallet_id, occurred_at);

CREATE INDEX IF NOT EXISTS idx_cbdc_p2p_recipient_time
    ON cbdc_p2p_transfers (recipient_wallet_id, occurred_at);

CREATE INDEX IF NOT EXISTS idx_cbdc_p2p_execution
    ON cbdc_p2p_transfers (execution_id);
