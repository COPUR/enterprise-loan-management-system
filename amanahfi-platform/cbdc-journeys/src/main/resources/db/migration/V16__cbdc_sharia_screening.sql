CREATE TABLE IF NOT EXISTS cbdc_sharia_screenings (
    screening_id            VARCHAR(128) PRIMARY KEY,
    execution_id            VARCHAR(128) NOT NULL,
    sender_wallet_id        VARCHAR(128) NOT NULL,
    receiver_wallet_id      VARCHAR(128) NOT NULL,
    mcc                     VARCHAR(16) NOT NULL,
    purpose_code            VARCHAR(64) NOT NULL,
    sharia_board_rule_id    VARCHAR(64) NOT NULL,
    decision                VARCHAR(32) NOT NULL,
    amount_minor            NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor  NUMERIC(38, 0) NOT NULL DEFAULT 0,
    currency                VARCHAR(3) NOT NULL,
    idempotency_key         VARCHAR(128) NOT NULL,
    audit_id                VARCHAR(128) NOT NULL,
    event_id                VARCHAR(64) NOT NULL,
    traceparent             VARCHAR(64) NOT NULL,
    req_hash                VARCHAR(64) NOT NULL,
    response_json           TEXT,
    screened_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_sharia_sender_idem UNIQUE (sender_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_sharia_amt CHECK (amount_minor > 0 AND swept_to_deposit_minor >= 0),
    CONSTRAINT chk_cbdc_sharia_dec CHECK (decision IN ('COMPLIANT'))
);

CREATE TABLE IF NOT EXISTS cbdc_sharia_merchant_classifications (
    wallet_id               VARCHAR(128) PRIMARY KEY,
    merchant_id             VARCHAR(64) NOT NULL,
    mcc                     VARCHAR(16) NOT NULL,
    purpose_code            VARCHAR(64) NOT NULL,
    acquirer_ref            VARCHAR(128) NOT NULL,
    attested_by             VARCHAR(128) NOT NULL,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL
);
