CREATE TABLE IF NOT EXISTS cbdc_jisr_settlements (
    settlement_id            VARCHAR(128) PRIMARY KEY,
    execution_id             VARCHAR(128) NOT NULL,
    corridor_id              VARCHAR(32)  NOT NULL,
    source_wallet_id         VARCHAR(128) NOT NULL,
    counterparty_cb_code     VARCHAR(32)  NOT NULL,
    counterparty_wallet_ref  VARCHAR(128) NOT NULL,
    source_currency          VARCHAR(3)   NOT NULL,
    target_currency          VARCHAR(3)   NOT NULL,
    source_amount_minor      NUMERIC(38, 0) NOT NULL,
    fx_rate_bps              BIGINT       NOT NULL,
    target_amount_minor      NUMERIC(38, 0) NOT NULL,
    jisr_tx_ref              VARCHAR(128),
    dry_run                  BOOLEAN      NOT NULL,
    status                   VARCHAR(24)  NOT NULL,
    initiated_by             VARCHAR(128) NOT NULL,
    hitl_challenge_id        VARCHAR(128),
    compliance_hold_reason   VARCHAR(256),
    compliance_decided_by    VARCHAR(128),
    compliance_decided_at    TIMESTAMP WITH TIME ZONE,
    idempotency_key          VARCHAR(128) NOT NULL,
    req_hash                 VARCHAR(64)  NOT NULL,
    audit_id                 VARCHAR(128) NOT NULL,
    event_id                 VARCHAR(64)  NOT NULL,
    traceparent              VARCHAR(64)  NOT NULL,
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    settled_at               TIMESTAMP WITH TIME ZONE,
    version                  BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_cbdc_jisr_corridor_idem UNIQUE (corridor_id, idempotency_key),
    CONSTRAINT chk_cbdc_jisr_status CHECK (status IN ('PENDING_HITL', 'SETTLED', 'REJECTED')),
    CONSTRAINT chk_cbdc_jisr_src_pos CHECK (source_amount_minor > 0),
    CONSTRAINT chk_cbdc_jisr_fx_pos CHECK (fx_rate_bps > 0),
    CONSTRAINT chk_cbdc_jisr_tgt_pos CHECK (target_amount_minor > 0)
);

CREATE TABLE IF NOT EXISTS cbdc_jisr_bilateral_legs (
    leg_id         VARCHAR(128) PRIMARY KEY,
    settlement_id  VARCHAR(128) NOT NULL REFERENCES cbdc_jisr_settlements(settlement_id),
    leg_side       VARCHAR(16)  NOT NULL,
    ledger_entry_id VARCHAR(128) UNIQUE,
    currency       VARCHAR(3)   NOT NULL,
    amount_minor   NUMERIC(38, 0) NOT NULL,
    leg_status     VARCHAR(24)  NOT NULL,
    posted_at      TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_cbdc_jisr_settlement_leg UNIQUE (settlement_id, leg_side),
    CONSTRAINT chk_cbdc_jisr_leg_side CHECK (leg_side IN ('SOURCE_DEBIT', 'TARGET_CREDIT')),
    CONSTRAINT chk_cbdc_jisr_leg_status CHECK (leg_status IN ('PENDING_HITL', 'POSTED', 'REVERSED')),
    CONSTRAINT chk_cbdc_jisr_leg_amount CHECK (amount_minor > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_jisr_corridor_cursor
    ON cbdc_jisr_settlements (corridor_id, created_at DESC, settlement_id DESC);

CREATE INDEX IF NOT EXISTS idx_cbdc_jisr_status_time
    ON cbdc_jisr_settlements (status, created_at DESC);
