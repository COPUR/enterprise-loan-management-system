CREATE TABLE IF NOT EXISTS cbdc_offline_devices (
    device_id         VARCHAR(128) PRIMARY KEY,
    wallet_id         VARCHAR(128) NOT NULL UNIQUE,
    public_key_b64    TEXT NOT NULL,
    last_nonce        BIGINT NOT NULL DEFAULT 0,
    last_voucher_hash VARCHAR(64) NOT NULL,
    registered_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    version           BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_cbdc_off_dev_nonce CHECK (last_nonce >= 0)
);

CREATE TABLE IF NOT EXISTS cbdc_offline_vouchers (
    voucher_id             VARCHAR(128) PRIMARY KEY,
    execution_id           VARCHAR(128) NOT NULL,
    payer_wallet_id        VARCHAR(128) NOT NULL,
    payee_wallet_id        VARCHAR(128) NOT NULL,
    device_id              VARCHAR(128) NOT NULL,
    idempotency_key        VARCHAR(128) NOT NULL,
    counter_nonce          BIGINT NOT NULL,
    amount_minor           NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor NUMERIC(38, 0) NOT NULL,
    currency               VARCHAR(3) NOT NULL,
    prev_voucher_hash      VARCHAR(64) NOT NULL,
    voucher_hash           VARCHAR(64) NOT NULL,
    signature_b64          TEXT NOT NULL,
    status                 VARCHAR(32) NOT NULL,
    audit_id               VARCHAR(128) NOT NULL,
    confirmation_event_id  VARCHAR(64) NOT NULL,
    traceparent            VARCHAR(64) NOT NULL,
    req_hash               VARCHAR(64) NOT NULL,
    response_json          TEXT,
    issued_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    reconciled_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_off_vch_payer_idem UNIQUE (payer_wallet_id, idempotency_key),
    CONSTRAINT uq_cbdc_off_vch_dev_nonce UNIQUE (device_id, counter_nonce),
    CONSTRAINT chk_cbdc_off_vch_amount_pos CHECK (amount_minor > 0),
    CONSTRAINT chk_cbdc_off_vch_nonce_pos CHECK (counter_nonce >= 1),
    CONSTRAINT chk_cbdc_off_vch_distinct CHECK (payer_wallet_id <> payee_wallet_id)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_off_vch_payer_time
    ON cbdc_offline_vouchers (payer_wallet_id, reconciled_at);

CREATE INDEX IF NOT EXISTS idx_cbdc_off_vch_payee_time
    ON cbdc_offline_vouchers (payee_wallet_id, reconciled_at);
