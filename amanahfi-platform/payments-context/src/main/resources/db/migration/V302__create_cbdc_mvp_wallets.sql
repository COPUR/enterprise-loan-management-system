CREATE TABLE IF NOT EXISTS cbdc_mvp_wallets (
    wallet_id VARCHAR(128) PRIMARY KEY,
    owner_id VARCHAR(128) NOT NULL,
    lfi_id VARCHAR(128) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    balance_minor BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    freeze_reason VARCHAR(256),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS cbdc_mvp_transfers (
    transfer_id VARCHAR(128) PRIMARY KEY,
    idempotency_key VARCHAR(128) NOT NULL UNIQUE,
    from_wallet_id VARCHAR(128) NOT NULL,
    to_wallet_id VARCHAR(128) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS cbdc_mvp_domain_events (
    event_id VARCHAR(128) PRIMARY KEY,
    topic VARCHAR(128) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    mandate_id VARCHAR(128),
    traceparent VARCHAR(64) NOT NULL,
    payload_json TEXT NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_cbdc_mvp_events_agg ON cbdc_mvp_domain_events (aggregate_id, occurred_at);
CREATE INDEX IF NOT EXISTS idx_cbdc_mvp_transfers_key ON cbdc_mvp_transfers (idempotency_key);
