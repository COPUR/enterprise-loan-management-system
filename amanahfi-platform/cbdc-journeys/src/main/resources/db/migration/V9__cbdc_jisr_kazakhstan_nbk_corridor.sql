-- ELMS-101: [DDH] Jisr Kazakhstan corridor (NBK lead participant) multi-CBDC cross-border settlement & governance
CREATE TABLE IF NOT EXISTS cbdc_jisr_kz_settlements (
    settlement_id            VARCHAR(128) PRIMARY KEY,
    execution_id             VARCHAR(128) NOT NULL,
    corridor_id              VARCHAR(32)  NOT NULL,
    lead_participant_cb_code VARCHAR(32)  NOT NULL,
    participant_bank_code    VARCHAR(64)  NOT NULL,
    source_wallet_id         VARCHAR(128) NOT NULL,
    counterparty_wallet_ref  VARCHAR(128) NOT NULL,
    source_currency          VARCHAR(3)   NOT NULL,
    target_currency          VARCHAR(3)   NOT NULL,
    source_amount_minor      NUMERIC(38, 0) NOT NULL,
    fx_rate_bps              BIGINT       NOT NULL,
    target_amount_minor      NUMERIC(38, 0) NOT NULL,
    governance_status        VARCHAR(48)  NOT NULL,
    control_state            VARCHAR(24)  NOT NULL,
    dry_run                  BOOLEAN      NOT NULL,
    jisr_gateway_ref         VARCHAR(128),
    initiated_by             VARCHAR(128) NOT NULL,
    hold_reason              VARCHAR(256),
    compliance_decided_by    VARCHAR(128),
    compliance_decided_at    TIMESTAMP WITH TIME ZONE,
    idempotency_key          VARCHAR(128) NOT NULL,
    req_hash                 VARCHAR(64)  NOT NULL,
    audit_id                 VARCHAR(128) NOT NULL,
    event_id                 VARCHAR(64)  NOT NULL,
    traceparent              VARCHAR(64)  NOT NULL,
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    booked_at                TIMESTAMP WITH TIME ZONE,
    settled_at               TIMESTAMP WITH TIME ZONE,
    reversed_at              TIMESTAMP WITH TIME ZONE,
    version                  BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_cbdc_jisr_kz_corridor_idem UNIQUE (corridor_id, idempotency_key),
    CONSTRAINT chk_cbdc_jisr_kz_state CHECK (control_state IN ('INITIATED', 'BOOKED', 'SETTLED', 'REVERSED')),
    CONSTRAINT chk_cbdc_jisr_kz_src_pos CHECK (source_amount_minor > 0),
    CONSTRAINT chk_cbdc_jisr_kz_fx_pos CHECK (fx_rate_bps > 0),
    CONSTRAINT chk_cbdc_jisr_kz_tgt_pos CHECK (target_amount_minor > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_jisr_kz_corridor_cursor
    ON cbdc_jisr_kz_settlements (corridor_id, created_at DESC, settlement_id DESC);

CREATE INDEX IF NOT EXISTS idx_cbdc_jisr_kz_state_time
    ON cbdc_jisr_kz_settlements (control_state, created_at DESC);
