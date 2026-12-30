-- ELMS-143: CBDC settlement timeout sweep-back and reconciliation (UC-CB-03 / ELMS-FS-23 / ELMS-F23)
CREATE TABLE IF NOT EXISTS cbdc_settlement_escrow_sweeps (
    settlement_id           VARCHAR(128) PRIMARY KEY,
    execution_id            VARCHAR(128) NOT NULL,
    source_wallet_id        VARCHAR(128) NOT NULL,
    counterparty_ref        VARCHAR(128) NOT NULL,
    amount_minor            NUMERIC(38, 0) NOT NULL,
    currency                VARCHAR(3)   NOT NULL,
    control_state           VARCHAR(24)  NOT NULL,
    swept_to_wallet_minor   NUMERIC(38, 0) NOT NULL DEFAULT 0,
    swept_to_deposit_minor  NUMERIC(38, 0) NOT NULL DEFAULT 0,
    reconciled              BOOLEAN      NOT NULL DEFAULT FALSE,
    initiated_by            VARCHAR(128) NOT NULL,
    reversal_reason         VARCHAR(256),
    idempotency_key         VARCHAR(128) NOT NULL,
    req_hash                VARCHAR(64)  NOT NULL,
    audit_id                VARCHAR(128) NOT NULL,
    event_id                VARCHAR(64)  NOT NULL,
    traceparent             VARCHAR(64)  NOT NULL,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    timeout_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    booked_at               TIMESTAMP WITH TIME ZONE,
    settled_at              TIMESTAMP WITH TIME ZONE,
    swept_back_at           TIMESTAMP WITH TIME ZONE,
    version                 BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_cbdc_escrow_wallet_idem UNIQUE (source_wallet_id, idempotency_key),
    CONSTRAINT chk_cbdc_escrow_state CHECK (control_state IN ('INITIATED', 'BOOKED', 'SETTLED', 'REVERSED')),
    CONSTRAINT chk_cbdc_escrow_amount_pos CHECK (amount_minor > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_escrow_state_timeout
    ON cbdc_settlement_escrow_sweeps (control_state, timeout_at ASC);

CREATE INDEX IF NOT EXISTS idx_cbdc_escrow_cursor
    ON cbdc_settlement_escrow_sweeps (created_at DESC, settlement_id DESC);
