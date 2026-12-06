CREATE TABLE IF NOT EXISTS cbdc_journey_mandates (
    mandate_id VARCHAR(128) PRIMARY KEY,
    agent_id VARCHAR(128) NOT NULL,
    holder_wallet_id VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    per_tx_cap_minor NUMERIC(38, 0) NOT NULL,
    daily_cap_minor NUMERIC(38, 0) NOT NULL,
    daily_spent_minor NUMERIC(38, 0) NOT NULL,
    daily_window_utc_date DATE NOT NULL,
    hitl_threshold_minor NUMERIC(38, 0) NOT NULL,
    allowed_journeys VARCHAR(256) NOT NULL,
    allowed_counterparties VARCHAR(4000) NOT NULL,
    allowed_corridors VARCHAR(4000) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    revocation_reason VARCHAR(256),
    version BIGINT
);

CREATE TABLE IF NOT EXISTS cbdc_ledger_wallets (
    wallet_id VARCHAR(128) PRIMARY KEY,
    lfi_code VARCHAR(64) NOT NULL,
    linked_deposit_account_id VARCHAR(128) NOT NULL,
    tier VARCHAR(16) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    balance_minor NUMERIC(38, 0) NOT NULL,
    deposit_swept_minor NUMERIC(38, 0) NOT NULL,
    offline_balance_minor NUMERIC(38, 0) NOT NULL,
    offline_cap_minor NUMERIC(38, 0) NOT NULL,
    frozen BOOLEAN NOT NULL,
    freeze_reason VARCHAR(256),
    version BIGINT
);

CREATE TABLE IF NOT EXISTS cbdc_hitl_approvals (
    challenge_id VARCHAR(128) PRIMARY KEY,
    journey_code VARCHAR(32) NOT NULL,
    mandate_id VARCHAR(128) NOT NULL,
    action_fingerprint VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    initiator_agent_id VARCHAR(128) NOT NULL,
    approver_id VARCHAR(128),
    decision_note VARCHAR(500),
    consumed BOOLEAN NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT
);

CREATE TABLE IF NOT EXISTS cbdc_journey_audits (
    audit_id VARCHAR(128) PRIMARY KEY,
    journey_code VARCHAR(32) NOT NULL,
    decision VARCHAR(32) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    agent_id VARCHAR(128) NOT NULL,
    mandate_id VARCHAR(128) NOT NULL,
    wallet_id VARCHAR(128) NOT NULL,
    traceparent VARCHAR(64) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS cbdc_journey_idempotency (
    composite_key VARCHAR(256) PRIMARY KEY,
    operation VARCHAR(128) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    denied BOOLEAN NOT NULL,
    http_status INTEGER NOT NULL,
    error_code VARCHAR(128),
    error_detail VARCHAR(500),
    response_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS cbdc_journey_outbox (
    ce_id VARCHAR(64) PRIMARY KEY,
    topic VARCHAR(128) NOT NULL,
    ce_type VARCHAR(128) NOT NULL,
    ce_specversion VARCHAR(16) NOT NULL,
    ce_source VARCHAR(128) NOT NULL,
    ce_time TIMESTAMP WITH TIME ZONE NOT NULL,
    traceparent VARCHAR(64) NOT NULL,
    mandate_id VARCHAR(128) NOT NULL,
    payload_json TEXT NOT NULL,
    delivery_status VARCHAR(16) NOT NULL
);