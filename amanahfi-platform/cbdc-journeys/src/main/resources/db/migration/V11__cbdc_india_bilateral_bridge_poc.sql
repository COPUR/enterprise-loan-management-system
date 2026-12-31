-- ELMS-64: [DDH] Bilateral CBDC bridge proof of concept with India (roadmap) — CBUAE Digital Dirham <-> RBI Digital Rupee
CREATE TABLE IF NOT EXISTS cbdc_india_bridge_settlements (
    settlement_id                VARCHAR(128) PRIMARY KEY,
    execution_id                 VARCHAR(128) NOT NULL,
    corridor_id                  VARCHAR(32)  NOT NULL,
    partner_central_bank_code    VARCHAR(32)  NOT NULL,
    participant_bank_code        VARCHAR(64)  NOT NULL,
    source_wallet_id             VARCHAR(128) NOT NULL,
    counterparty_einr_ref        VARCHAR(128) NOT NULL,
    source_currency              VARCHAR(3)   NOT NULL,
    target_currency              VARCHAR(3)   NOT NULL,
    source_amount_minor          NUMERIC(38, 0) NOT NULL,
    quote_id                     VARCHAR(128) NOT NULL,
    fx_rate_bps                  BIGINT       NOT NULL,
    target_amount_minor          NUMERIC(38, 0) NOT NULL,
    compliance_screening_status  VARCHAR(32)  NOT NULL,
    poc_status                   VARCHAR(48)  NOT NULL,
    control_state                VARCHAR(24)  NOT NULL,
    dry_run                      BOOLEAN      NOT NULL,
    rbi_bridge_ref               VARCHAR(128),
    initiated_by                 VARCHAR(128) NOT NULL,
    hold_reason                  VARCHAR(256),
    compliance_decided_by        VARCHAR(128),
    compliance_decided_at        TIMESTAMP WITH TIME ZONE,
    idempotency_key              VARCHAR(128) NOT NULL,
    req_hash                     VARCHAR(64)  NOT NULL,
    audit_id                     VARCHAR(128) NOT NULL,
    event_id                     VARCHAR(64)  NOT NULL,
    traceparent                  VARCHAR(64)  NOT NULL,
    created_at                   TIMESTAMP WITH TIME ZONE NOT NULL,
    booked_at                    TIMESTAMP WITH TIME ZONE,
    settled_at                   TIMESTAMP WITH TIME ZONE,
    reversed_at                  TIMESTAMP WITH TIME ZONE,
    version                      BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_cbdc_india_bridge_corridor_idem UNIQUE (corridor_id, idempotency_key),
    CONSTRAINT chk_cbdc_india_bridge_state CHECK (control_state IN ('INITIATED', 'BOOKED', 'SETTLED', 'REVERSED')),
    CONSTRAINT chk_cbdc_india_bridge_src_pos CHECK (source_amount_minor > 0),
    CONSTRAINT chk_cbdc_india_bridge_fx_pos CHECK (fx_rate_bps > 0),
    CONSTRAINT chk_cbdc_india_bridge_tgt_pos CHECK (target_amount_minor > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_india_bridge_corridor_cursor
    ON cbdc_india_bridge_settlements (corridor_id, created_at DESC, settlement_id DESC);

CREATE INDEX IF NOT EXISTS idx_cbdc_india_bridge_state_time
    ON cbdc_india_bridge_settlements (control_state, created_at DESC);
