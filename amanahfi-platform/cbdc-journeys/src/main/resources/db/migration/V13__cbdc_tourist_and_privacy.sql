CREATE TABLE IF NOT EXISTS cbdc_tourist_wallets (
    wallet_id               VARCHAR(128) PRIMARY KEY,
    owner_subject           VARCHAR(128) NOT NULL,
    lfi_code                VARCHAR(32) NOT NULL,
    passport_country        VARCHAR(3) NOT NULL,
    passport_hash           VARCHAR(64) NOT NULL,
    tier                    VARCHAR(16) NOT NULL,
    residency_status        VARCHAR(32) NOT NULL,
    status                  VARCHAR(16) NOT NULL,
    currency                VARCHAR(3) NOT NULL,
    linked_deposit_id       VARCHAR(128),
    exit_expires_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    defunded_minor          NUMERIC(38, 0) NOT NULL DEFAULT 0,
    exit_border_port        VARCHAR(64),
    redemption_account_ref  VARCHAR(128),
    audit_id                VARCHAR(128) NOT NULL,
    event_id                VARCHAR(64) NOT NULL,
    traceparent             VARCHAR(64) NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    version                 BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_cbdc_tour_status CHECK (status IN ('ACTIVE', 'EXITED')),
    CONSTRAINT chk_cbdc_tour_defund CHECK (defunded_minor >= 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_tour_owner
    ON cbdc_tourist_wallets (owner_subject, status);

CREATE TABLE IF NOT EXISTS cbdc_privacy_payments (
    transfer_id                 VARCHAR(128) PRIMARY KEY,
    execution_id                VARCHAR(128) NOT NULL,
    payer_wallet_id             VARCHAR(128) NOT NULL,
    payee_wallet_id             VARCHAR(128) NOT NULL,
    payer_alias                 VARCHAR(64) NOT NULL,
    payee_alias                 VARCHAR(64) NOT NULL,
    idempotency_key             VARCHAR(128) NOT NULL,
    disclosure_level            VARCHAR(32) NOT NULL,
    identity_disclosed          BOOLEAN NOT NULL,
    amount_minor                NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor      NUMERIC(38, 0) NOT NULL DEFAULT 0,
    small_value_threshold_minor NUMERIC(38, 0) NOT NULL,
    currency                    VARCHAR(3) NOT NULL,
    audit_id                    VARCHAR(128) NOT NULL,
    event_id                    VARCHAR(64) NOT NULL,
    traceparent                 VARCHAR(64) NOT NULL,
    req_hash                    VARCHAR(64) NOT NULL,
    response_json               TEXT,
    occurred_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_priv_payer_idem UNIQUE (payer_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_priv_disc CHECK (disclosure_level IN ('CONTROLLED_ANONYMOUS', 'FULL_IDENTITY')),
    CONSTRAINT chk_cbdc_priv_amt CHECK (amount_minor > 0 AND swept_to_deposit_minor >= 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_priv_time
    ON cbdc_privacy_payments (occurred_at);
