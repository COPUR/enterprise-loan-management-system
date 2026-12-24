CREATE TABLE IF NOT EXISTS cbdc_merchant_qr_codes (
    qr_id              VARCHAR(128) PRIMARY KEY,
    merchant_wallet_id VARCHAR(128) NOT NULL,
    merchant_id        VARCHAR(128) NOT NULL,
    channel            VARCHAR(32) NOT NULL,
    qr_type            VARCHAR(32) NOT NULL,
    amount_minor       NUMERIC(38, 0),
    currency           VARCHAR(3) NOT NULL,
    qr_payload         TEXT NOT NULL,
    status             VARCHAR(32) NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    version            BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_cbdc_mqr_channel CHECK (channel IN ('IN_STORE', 'ONLINE')),
    CONSTRAINT chk_cbdc_mqr_type CHECK (qr_type IN ('DYNAMIC', 'STATIC')),
    CONSTRAINT chk_cbdc_mqr_status CHECK (status IN ('OPEN', 'SETTLED')),
    CONSTRAINT chk_cbdc_mqr_amount_pos CHECK (amount_minor IS NULL OR amount_minor > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_mqr_wallet_time
    ON cbdc_merchant_qr_codes (merchant_wallet_id, created_at);

CREATE TABLE IF NOT EXISTS cbdc_merchant_qr_payments (
    payment_id             VARCHAR(128) PRIMARY KEY,
    execution_id           VARCHAR(128) NOT NULL,
    qr_id                  VARCHAR(128) NOT NULL,
    merchant_id            VARCHAR(128) NOT NULL,
    source_wallet_id       VARCHAR(128) NOT NULL,
    merchant_wallet_id     VARCHAR(128) NOT NULL,
    idempotency_key        VARCHAR(128) NOT NULL,
    channel                VARCHAR(32) NOT NULL,
    qr_type                VARCHAR(32) NOT NULL,
    amount_minor           NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor NUMERIC(38, 0) NOT NULL,
    currency               VARCHAR(3) NOT NULL,
    status                 VARCHAR(32) NOT NULL,
    audit_id               VARCHAR(128) NOT NULL,
    confirmation_event_id  VARCHAR(64) NOT NULL,
    traceparent            VARCHAR(64) NOT NULL,
    req_hash               VARCHAR(64) NOT NULL,
    response_json          TEXT,
    occurred_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_mqr_pay_source_idem UNIQUE (source_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_mqr_pay_amount_pos CHECK (amount_minor > 0),
    CONSTRAINT chk_cbdc_mqr_pay_distinct_wallets CHECK (source_wallet_id <> merchant_wallet_id)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_mqr_pay_qr_time
    ON cbdc_merchant_qr_payments (qr_id, occurred_at);

CREATE INDEX IF NOT EXISTS idx_cbdc_mqr_pay_merchant_time
    ON cbdc_merchant_qr_payments (merchant_wallet_id, occurred_at);
