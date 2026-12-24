CREATE TABLE IF NOT EXISTS cbdc_programmable_escrows (
    escrow_id                 VARCHAR(128) PRIMARY KEY,
    source_wallet_id          VARCHAR(128) NOT NULL,
    beneficiary_wallet_id     VARCHAR(128) NOT NULL,
    program_kind              VARCHAR(32) NOT NULL,
    condition_type            VARCHAR(128) NOT NULL,
    allowed_merchant_category VARCHAR(64),
    amount_minor              NUMERIC(38, 0) NOT NULL,
    currency                  VARCHAR(3) NOT NULL,
    status                    VARCHAR(32) NOT NULL,
    created_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at                TIMESTAMP WITH TIME ZONE NOT NULL,
    settled_at                TIMESTAMP WITH TIME ZONE,
    version                   BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_cbdc_esc_kind CHECK (program_kind IN ('ESCROW', 'CONDITIONAL_RELEASE', 'PREPAID_VOUCHER')),
    CONSTRAINT chk_cbdc_esc_status CHECK (status IN ('LOCKED', 'RELEASED', 'REFUNDED')),
    CONSTRAINT chk_cbdc_esc_amount_pos CHECK (amount_minor > 0),
    CONSTRAINT chk_cbdc_esc_distinct CHECK (source_wallet_id <> beneficiary_wallet_id)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_esc_source_time
    ON cbdc_programmable_escrows (source_wallet_id, created_at);

CREATE TABLE IF NOT EXISTS cbdc_g2p_disbursements (
    batch_id              VARCHAR(128) PRIMARY KEY,
    execution_id          VARCHAR(128) NOT NULL,
    source_wallet_id      VARCHAR(128) NOT NULL,
    program_type          VARCHAR(32) NOT NULL,
    idempotency_key       VARCHAR(128) NOT NULL,
    recipient_count       INTEGER NOT NULL,
    total_disbursed_minor NUMERIC(38, 0) NOT NULL,
    total_swept_minor     NUMERIC(38, 0) NOT NULL,
    currency              VARCHAR(3) NOT NULL,
    status                VARCHAR(32) NOT NULL,
    audit_id              VARCHAR(128) NOT NULL,
    event_id              VARCHAR(64) NOT NULL,
    traceparent           VARCHAR(64) NOT NULL,
    req_hash              VARCHAR(64) NOT NULL,
    response_json         TEXT,
    occurred_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_g2p_source_idem UNIQUE (source_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_g2p_program CHECK (program_type IN ('SALARY', 'SUBSIDY', 'SOCIAL_GRANT')),
    CONSTRAINT chk_cbdc_g2p_total_pos CHECK (total_disbursed_minor > 0),
    CONSTRAINT chk_cbdc_g2p_cnt_pos CHECK (recipient_count > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_g2p_source_time
    ON cbdc_g2p_disbursements (source_wallet_id, occurred_at);
