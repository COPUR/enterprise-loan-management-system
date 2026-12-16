CREATE TABLE IF NOT EXISTS cbdc_interbank_settlements (
    settlement_id           VARCHAR(128) PRIMARY KEY,
    execution_id            VARCHAR(128) NOT NULL,
    sender_wallet_id        VARCHAR(128) NOT NULL,
    sender_lfi_code         VARCHAR(32) NOT NULL,
    receiver_wallet_id      VARCHAR(128) NOT NULL,
    receiver_lfi_code       VARCHAR(32) NOT NULL,
    idempotency_key         VARCHAR(128) NOT NULL,
    settlement_window       VARCHAR(32) NOT NULL,
    amount_minor            NUMERIC(38, 0) NOT NULL,
    swept_to_deposit_minor  NUMERIC(38, 0) NOT NULL DEFAULT 0,
    currency                VARCHAR(3) NOT NULL,
    status                  VARCHAR(24) NOT NULL,
    audit_id                VARCHAR(128) NOT NULL,
    event_id                VARCHAR(64) NOT NULL,
    traceparent             VARCHAR(64) NOT NULL,
    req_hash                VARCHAR(64) NOT NULL,
    response_json           TEXT,
    settled_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_cbdc_cebm_sender_idem UNIQUE (sender_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_cebm_amt CHECK (amount_minor > 0 AND swept_to_deposit_minor >= 0),
    CONSTRAINT chk_cbdc_cebm_status CHECK (status IN ('SETTLED'))
);

CREATE INDEX IF NOT EXISTS idx_cbdc_cebm_time
    ON cbdc_interbank_settlements (settled_at);

CREATE TABLE IF NOT EXISTS cbdc_supervisory_reports (
    report_id                   VARCHAR(128) PRIMARY KEY,
    observer_subject            VARCHAR(128) NOT NULL,
    active_wallets              BIGINT NOT NULL,
    frozen_wallets              BIGINT NOT NULL,
    online_circulation_minor    NUMERIC(38, 0) NOT NULL,
    offline_float_minor         NUMERIC(38, 0) NOT NULL,
    total_daily_spent_minor     NUMERIC(38, 0) NOT NULL,
    settled_interbank_count     BIGINT NOT NULL,
    audited_decision_count      BIGINT NOT NULL,
    frozen_wallet_ids_json      TEXT NOT NULL,
    near_limit_wallet_ids_json  TEXT NOT NULL,
    audit_id                    VARCHAR(128) NOT NULL,
    event_id                    VARCHAR(64) NOT NULL,
    traceparent                 VARCHAR(64) NOT NULL,
    observed_at                 TIMESTAMP WITH TIME ZONE NOT NULL
);
