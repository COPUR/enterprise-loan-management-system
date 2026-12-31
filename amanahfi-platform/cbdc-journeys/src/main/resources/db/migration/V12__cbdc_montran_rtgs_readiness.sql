-- ELMS-103: [DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming)
CREATE TABLE IF NOT EXISTS cbdc_montran_rtgs_instructions (
    instruction_id           VARCHAR(128) PRIMARY KEY,
    execution_id             VARCHAR(128) NOT NULL,
    platform_code            VARCHAR(32)  NOT NULL,
    operation_type           VARCHAR(40)  NOT NULL,
    lfi_bic_code             VARCHAR(32)  NOT NULL,
    cbdc_wallet_id           VARCHAR(128) NOT NULL,
    rtgs_reserve_account_ref VARCHAR(128) NOT NULL,
    currency                 VARCHAR(3)   NOT NULL,
    amount_minor             NUMERIC(38, 0) NOT NULL,
    readiness_status         VARCHAR(48)  NOT NULL,
    control_state            VARCHAR(24)  NOT NULL,
    dry_run                  BOOLEAN      NOT NULL,
    montran_uetr             VARCHAR(128),
    iso20022_message_type    VARCHAR(32)  NOT NULL,
    initiated_by             VARCHAR(128) NOT NULL,
    hold_reason              VARCHAR(256),
    approver_subject         VARCHAR(128),
    approved_at              TIMESTAMP WITH TIME ZONE,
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
    CONSTRAINT uq_cbdc_montran_rtgs_platform_idem UNIQUE (platform_code, idempotency_key),
    CONSTRAINT chk_cbdc_montran_rtgs_op_type CHECK (operation_type IN ('MINT_ISSUANCE', 'BURN_REDEMPTION', 'HIGH_VALUE_LIQUIDITY_TRANSFER')),
    CONSTRAINT chk_cbdc_montran_rtgs_state CHECK (control_state IN ('INITIATED', 'BOOKED', 'SETTLED', 'REVERSED')),
    CONSTRAINT chk_cbdc_montran_rtgs_amt_pos CHECK (amount_minor > 0)
);

CREATE INDEX IF NOT EXISTS idx_cbdc_montran_rtgs_platform_cursor
    ON cbdc_montran_rtgs_instructions (platform_code, created_at DESC, instruction_id DESC);

CREATE INDEX IF NOT EXISTS idx_cbdc_montran_rtgs_state_time
    ON cbdc_montran_rtgs_instructions (control_state, created_at DESC);
